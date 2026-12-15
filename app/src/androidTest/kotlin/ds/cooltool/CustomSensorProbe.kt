package ds.cooltool

import android.app.Instrumentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.provider.DocumentsContract
import ds.cooltool.custom.CustomReader
import ds.cooltool.metrics.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*

/** Ordinary-app-UID worker checks. Reports statuses, never measured device readings. */
object CustomSensorProbe {
    fun run(instrumentation: Instrumentation): Bundle = runBlocking {
        val reader = CustomReader(instrumentation.targetContext)
        val result = Bundle()
        fixtureGrants(instrumentation)
        fun document(id: String) = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(sourceKind = CustomSourceKind.Document, pattern = "value=([0-9.]+)", formula = "x*2"),
            binding = CustomBinding(CustomSourceKind.Document,
                DocumentsContract.buildDocumentUri("ds.cooltool.custom.fixtures", id).toString()))
        withTimeout(30_000) {
            for (path in listOf("/proc/meminfo", "/proc/uptime", "/proc/loadavg")) {
                val attribute = CustomSensor(title = "Proc", shortLabel = "P", unit = MetricUnit.Scalar,
                    recipe = CustomRecipe(pattern = if (path == "/proc/meminfo") "(?m)^Cached:\\s+([0-9]+)" else "(?m)^([0-9.]+)"),
                    binding = CustomBinding(CustomSourceKind.Attribute, path))
                val proc = reader.read(attribute)
                check(proc.state != SampleState.Waiting && proc.state != SampleState.Stale) { "proc worker did not finish" }
                if (proc.state != SampleState.Ready) check(proc.value == null && proc.sampledAtMillis == null)
                result.putString(path, "${proc.state}; ${proc.reason.orEmpty()}")
            }
            val ready = reader.run(document("ok"))
            check(ready.sample.value == MetricValue.Number(25.0)) { "SAF fixture failed: ${ready.sample.reason}; ${ready.details}" }
            check(ready.details.contains("Replacement: 12.5"))
            result.putString("saf", "ready, groups/replacement/formula preview")
            for (id in listOf("oversize", "badutf8", "pipe", "virtual")) {
                val sample = reader.read(document(id))
                check(sample.state == SampleState.Unavailable && sample.value == null && sample.sampledAtMillis == null) {
                    "$id: ${sample.state}; ${sample.reason}"
                }
                result.putString(id, "rejected without zero or successful timestamp")
            }
            check(reader.read(document("denied")).state == SampleState.PermissionRequired) { "revocation" }
            result.putString("revocation", "permission required")
            val validation = reader.run(document("hangopen"), validateOnly = true)
            check(validation.valid) { "Apply validation tried to read a source" }
            result.putString("apply", "validated without opening source")
            coroutineScope {
                val one = async { reader.read(document("hangopen")) }
                val two = async { reader.read(document("hangquery")) }
                delay(300)
                check(reader.read(document("ok")).state == SampleState.Unavailable) { "overload" }
                check(one.await().state == SampleState.Unavailable) { "hangopen" }
                check(two.await().state == SampleState.Unavailable) { "hangquery" }
            }
            // Allow the Android binder-death callbacks to run; never force-free a live slot.
            delay(500)
            check(reader.read(document("ok")).state == SampleState.Ready) { "recovery after hangs" }
            result.putString("containment", "two hung workers stopped; overload rejected; healthy work recovered")
            val cancellation = launch { reader.read(document("hangopen")) }
            delay(300)
            cancellation.cancelAndJoin()
            delay(500)
            check(reader.read(document("ok")).state == SampleState.Ready) { "recovery after cancel" }
            result.putString("cancel", "cancelled worker cleaned up; healthy work recovered")
            verifyEditor(instrumentation, result)
            fixtureGrants(instrumentation, revoke = true)
            check(reader.read(document("ok")).state == SampleState.PermissionRequired) { "real URI revocation" }
            result.putString("actual_revocation", "provider URI grant revoked; ordinary worker reports permission required")
        }
        result
    }

    private suspend fun fixtureGrants(instrumentation: Instrumentation, revoke: Boolean = false) {
        val granted = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { granted.complete(Unit) }
        }
        val context = instrumentation.targetContext
        ContextCompat.registerReceiver(context, receiver, IntentFilter("ds.cooltool.custom.FIXTURES_READY"),
            ContextCompat.RECEIVER_EXPORTED)
        try {
            instrumentation.context.startActivity(Intent().setClassName("ds.cooltool.fixtures",
                "ds.cooltool.fixtures.CustomFixtureGrantActivity").putExtra("revoke", revoke)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(5000) { granted.await() }
        } finally { context.unregisterReceiver(receiver) }
    }

    private suspend fun verifyEditor(instrumentation: Instrumentation, result: Bundle) {
        val graph = instrumentation.targetContext.applicationContext as CoolToolApplication
        val store = graph.profileStore
        val original = store.profiles.first().activeId
        val id = "qa_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val second = id + "_copy"
        val uri = DocumentsContract.buildDocumentUri("ds.cooltool.custom.fixtures", "ok")
        val resolver = instrumentation.targetContext.contentResolver
        val grants = withContext(Dispatchers.Main) { graph.customDocuments }
        suspend fun hasGrant() = withContext(Dispatchers.Main) {
            resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }
        suspend fun awaitGrant(expected: Boolean, message: String) {
            withTimeoutOrNull(5_000) { while (hasGrant() != expected) delay(50) } ?: error(message)
        }
        try {
            store.update { it.add("Temporary grant QA", ProfileContent(), id).select(id) }
            val location = withContext(Dispatchers.Main) { grants.take(uri) }
            check(location == uri.toString() && hasGrant()) { "selection did not acquire a persistable grant" }
            val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
                recipe = CustomRecipe(sourceKind = CustomSourceKind.Document, pattern = "value=([0-9.]+)"),
                binding = CustomBinding(CustomSourceKind.Document, location))
            store.update { collection ->
                collection.edit(id, collection.active.revision) {
                    it.copy(appearance = it.appearance.withCustomSensorAdded(sensor))
                }
            }
            awaitGrant(true, "saved binding lost its grant")
            val content = store.profiles.first().active.content
            store.update { it.add("Temporary grant copy", content.withCustomIds(content.appearance.registry.customSensors.associate { it.id to PanelMetric.newCustom() }), second) }
            store.update { collection ->
                collection.edit(id, collection.active.revision) { it.deleteCustomSensor(sensor.id) }
            }
            delay(300)
            check(hasGrant()) { "Delete revoked a grant still referenced by another profile" }
            store.update { it.delete(second, null) }
            awaitGrant(false, "Last reference deletion leaked its grant")
            result.putString("grants", "selection keeps a grant; duplicate profile retains shared grant; last deletion releases it")
        } finally {
            withContext(NonCancellable) {
                store.update { current ->
                    var restored = current.select(original)
                    if (restored.profiles.any { it.id == second }) restored = restored.delete(second, null)
                    if (restored.profiles.any { it.id == id }) restored = restored.delete(id, null)
                    restored
                }
            }
        }
    }
}
