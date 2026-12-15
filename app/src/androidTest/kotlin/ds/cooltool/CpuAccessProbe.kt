package ds.cooltool

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.SampleState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import ds.cooltool.metrics.CpuMethod
import ds.cooltool.metrics.SourceRequest
import ds.cooltool.metrics.MetricValue
import ds.cooltool.sensors.SystemCpuMetricSource
import ds.cooltool.sensors.FrequencyMetricSource
import ds.cooltool.metrics.CpuMethodSource
import ds.cooltool.metrics.MetricUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Test-APK-only capability probe, executed inside the target application's process.
 * Reports access/provider states, never counter values. A successful run is not OEM-wide CPU support.
 */
class CpuAccessProbe : Instrumentation() {
    private var bitcoinPreset = false
    private var panelBehavior = false
    private var equalizer = false
    private var equalizerDenied = false
    private var equalizerAlt = false
    private var catalog = false
    private var cpuMethod: CpuMethod? = null
    private var cpuLoad = false
    private var cpuCompare = false
    private var memory = false
    private var currentNow = false
    private var customSensors = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        bitcoinPreset = arguments?.getString("bitcoinPreset") == "true"
        panelBehavior = arguments?.getString("panelBehavior") == "true"
        equalizer = arguments?.getString("equalizer") == "true"
        equalizerDenied = arguments?.getString("equalizerDenied") == "true"
        equalizerAlt = arguments?.getString("equalizerAlt") == "true"
        catalog = arguments?.getString("catalog") == "true"
        cpuMethod = CpuMethod.entries.firstOrNull { it.id == arguments?.getString("cpuMethod") }
        cpuLoad = arguments?.getString("cpuLoad") == "true"
        cpuCompare = arguments?.getString("cpuCompare") == "true"
        memory = arguments?.getString("memory") == "true"
        currentNow = arguments?.getString("currentNow") == "true"
        customSensors = arguments?.getString("customSensors") == "true"
        start()
    }

    override fun onStart() {
        if (bitcoinPreset) {
            try { finish(Activity.RESULT_OK, BitcoinPresetProbe.run(this)) }
            catch (error: Exception) {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", error.stackTraceToString()) })
            }
            return
        }
        if (panelBehavior) {
            try { finish(Activity.RESULT_OK, PanelBehaviorProbe.run(this)) }
            catch (error: Exception) {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", error.stackTraceToString()) })
            }
            return
        }
        if (equalizerAlt) {
            try { finish(Activity.RESULT_OK, EqualizerAltProbe.run(this)) }
            catch (error: Exception) {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", error.message ?: error.javaClass.simpleName) })
            }
            return
        }
        if (equalizer) {
            try { finish(Activity.RESULT_OK, EqualizerProbe.run(this, equalizerDenied)) }
            catch (error: Exception) {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", error.message ?: error.javaClass.simpleName) })
            }
            return
        }
        if (customSensors) {
            try { finish(Activity.RESULT_OK, CustomSensorProbe.run(this)) }
            catch (error: Exception) {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", error.message ?: error.javaClass.simpleName) })
            }
            return
        }
        if (currentNow) {
            inspectCurrentNow()
            return
        }
        if (memory) {
            inspectMemoryMethods()
            return
        }
        cpuMethod?.let {
            inspectCpuMethod(it)
            return
        }
        if (catalog) {
            inspectCatalog()
            return
        }
        val results = Bundle()
        fun access(path: String): String = try {
            val fd = Os.open(path, OsConstants.O_RDONLY or OsConstants.O_CLOEXEC, 0)
            try {
                if (Os.read(fd, ByteArray(256), 0, 256) > 0) "readable" else "empty"
            } finally { Os.close(fd) }
        } catch (error: ErrnoException) {
            when (error.errno) {
                OsConstants.EACCES, OsConstants.EPERM -> "denied"
                OsConstants.ENOENT, OsConstants.ENOTDIR -> "absent"
                else -> "read-error-${error.errno}"
            }
        } catch (_: SecurityException) {
            "denied"
        }
        listOf("/proc/stat", "/proc/uptime", "/proc/loadavg", "/proc/schedstat",
            "/proc/pressure/cpu", "/sys/devices/system/cpu/online",
            "/sys/devices/system/cpu/present").forEach { results.putString(it, access(it)) }
        val root = File("/sys/devices/system/cpu")
        val cpus = root.listFiles()?.filter { it.name.matches(Regex("cpu[0-9]+")) }?.take(256).orEmpty()
        var stateCount = 0
        var readableCount = 0
        var coveredCpus = 0
        cpus.forEach { cpu ->
            results.putString("${cpu.name}/cpuidle", try {
                Os.stat(cpu.resolve("cpuidle").path)
                "present; listing=${cpu.resolve("cpuidle").listFiles()?.size ?: "denied"}"
            } catch (error: ErrnoException) {
                when (error.errno) {
                    OsConstants.ENOENT -> "absent"
                    OsConstants.EACCES, OsConstants.EPERM -> "denied"
                    else -> "stat-error-${error.errno}"
                }
            })
            val states = cpu.resolve("cpuidle").listFiles()
                ?.filter { it.name.matches(Regex("state[0-9]+")) }?.take(32).orEmpty()
            stateCount += states.size
            val readable = states.count { access(it.resolve("time").path) == "readable" }
            readableCount += readable
            if (states.isNotEmpty() && readable == states.size) coveredCpus++
        }
        results.putString("cpuidle", "listedCpus=${cpus.size}; listedStates=$stateCount; readableStates=$readableCount; fullyCoveredCpus=$coveredCpus")
        if (cpus.isNotEmpty() && coveredCpus == cpus.size) {
            fun idleTimes(): Map<String, Long> = cpus.associate { cpu ->
                val times = cpu.resolve("cpuidle").listFiles().orEmpty()
                    .filter { it.name.matches(Regex("state[0-9]+")) }.take(32)
                    .map { state -> state.resolve("time").bufferedReader().use { it.readLine().toLong() } }
                cpu.name to times.fold(0L, Math::addExact)
            }
            try {
                val onlineBefore = root.resolve("online").readText().trim()
                var previous = idleTimes()
                var before = SystemClock.uptimeMillis()
                var elapsedBefore = SystemClock.elapsedRealtime()
                var validWindows = 0
                var validElapsedWindows = 0
                var suspendWindows = 0
                repeat(3) {
                    SystemClock.sleep(1_000)
                    val next = idleTimes()
                    val now = SystemClock.uptimeMillis()
                    val elapsedNow = SystemClock.elapsedRealtime()
                    val elapsedMicros = (now - before) * 1_000
                    val wallMicros = (elapsedNow - elapsedBefore) * 1_000
                    if (wallMicros - elapsedMicros > 10_000) suspendWindows++
                    if (next.keys == previous.keys && next.all { (cpu, time) ->
                            val delta = time - previous.getValue(cpu)
                            delta in 0..elapsedMicros
                        }) validWindows++
                    if (next.keys == previous.keys && next.all { (cpu, time) ->
                            val delta = time - previous.getValue(cpu)
                            delta in 0..wallMicros
                        }) validElapsedWindows++
                    previous = next
                    before = now
                    elapsedBefore = elapsedNow
                }
                results.putString("cpuidleDeltas", "validAwakeWindows=$validWindows/3; validElapsedWindows=$validElapsedWindows/3; suspendWindows=$suspendWindows; onlineSetUnchanged=${onlineBefore == root.resolve("online").readText().trim()}; delta plausibility only, not reference accuracy")
            } catch (_: Exception) {
                results.putString("cpuidleDeltas", "read-or-counter-validation-failed")
            }
        }
        results.putString("scope", "target-app instrumentation; access-only, no utilization claim")
        finish(Activity.RESULT_OK, results)
    }

    private fun inspectCurrentNow() {
        val results = Bundle()
        val primary = ds.cooltool.sensors.AndroidCurrentNowSource(targetContext).read(SystemClock.elapsedRealtime())
        results.putString("current_now", primary.state.name)
        results.putString("source_kind", "framework_only")
        runBlocking {
            val request = MutableStateFlow(SourceRequest(mapOf(PanelMetric.BatteryCurrent to 1000)))
            val sample = withTimeoutOrNull(5000) {
                ds.cooltool.sensors.CurrentMetricSource(targetContext).frames(request)
                    .first { it[PanelMetric.BatteryCurrent]?.state != SampleState.Waiting }
                    .getValue(PanelMetric.BatteryCurrent)
            }
            results.putString("production_provider", sample?.state?.name ?: "timeout")
            results.putString("finite_mA", ((sample?.value as? MetricValue.Number)?.value?.isFinite() == true).toString())
        }
        finish(Activity.RESULT_OK, results)
    }

    private fun inspectMemoryMethods() {
        val results = Bundle()
        runBlocking {
            ds.cooltool.metrics.MemoryMethod.entries.forEach { method ->
                val request = MutableStateFlow(SourceRequest(
                    intervals = ds.cooltool.metrics.memoryMetrics.associateWith { 1000L },
                    memoryMethod = method,
                ))
                val frame = withTimeoutOrNull(5000) {
                    ds.cooltool.sensors.MemoryMetricSource(targetContext).frames(request)
                        .first { it.values.all { sample -> sample.state != SampleState.Waiting } }
                }
                val values = frame?.values
                results.putString(method.id, if (values?.all { it.state == SampleState.Ready &&
                        it.memoryMethod == method && (it.value as? MetricValue.Number)?.value?.isFinite() == true } == true) {
                    val available = (frame.getValue(PanelMetric.MemoryAvailable).value as MetricValue.Number).value
                    val total = (frame.getValue(PanelMetric.MemoryTotal).value as MetricValue.Number).value
                    if (available >= 0 && total > 0 && available <= total)
                        "Ready; coherent system MiB; target app UID"
                    else "invalid relationships"
                } else "Unavailable or timeout")
            }
        }
        finish(Activity.RESULT_OK, results)
    }

    /** Bounded test-only workers, never shipped or used as the measurement source. */
    private fun inspectCpuMethod(method: CpuMethod) {
        val results = Bundle()
        val workers = mutableListOf<java.lang.Process>()
        try {
            suspend fun collect(): List<Double> {
                val values = mutableListOf<Double>()
                var latest = MetricSample()
                withTimeoutOrNull(23_000) {
                    CpuMethodSource(SystemCpuMetricSource((targetContext.applicationContext as CoolToolApplication).shellLink), FrequencyMetricSource()).frames(MutableStateFlow(SourceRequest(
                        intervals = mapOf(PanelMetric.CpuSystem to 1_000), cpuMethod = method,
                    ))).collect { frame ->
                        latest = frame[PanelMetric.CpuSystem] ?: MetricSample()
                        if (latest.state == SampleState.Ready) {
                            (latest.value as? MetricValue.Number)?.value?.let(values::add)
                        }
                    }
                }
                results.putString("state", latest.state.name)
                results.putString("unit", ds.cooltool.metrics.metricUnit(PanelMetric.CpuSystem, latest).name)
                results.putBoolean("rawPresent", latest.cpuRawValue != null)
                results.putBoolean("referencePresent", latest.cpuReference?.let { it > 0 } == true)
                if (latest.state != SampleState.Ready) results.putString("reason", latest.reason)
                return values
            }
            val baseline = if (cpuCompare) runBlocking { collect() } else emptyList()
            if (cpuLoad || cpuCompare) repeat(4) {
                workers += ProcessBuilder("/system/bin/toybox", "sha256sum", "/dev/zero")
                    .redirectOutput(File("/dev/null")).redirectError(File("/dev/null")).start()
            }
            val values = runBlocking { collect() }
            results.putString("cpuMethod", method.id)
            results.putString("result", "readyFrames=${values.size}; workloadRequested=${cpuLoad || cpuCompare}" +
                if (method.unit == MetricUnit.Percent) "; activityAbove25Seen=${values.any { it >= 25.0 }}" else "")
            if (cpuCompare) results.putString("comparison",
                if (values.isEmpty() || baseline.isEmpty()) "insufficient-valid-windows"
                else "baselineReadyFrames=${baseline.size}; loadedMeanHigher=${values.average() > baseline.average()}; riseAbove10Points=${values.average() - baseline.average() > 10.0}")
            results.putString("scope", "target-app UID; production provider; bounded 23 s per phase; not calibrated accuracy")
        } finally {
            workers.forEach { it.destroyForcibly() }
            workers.forEach { it.waitFor() }
        }
        finish(Activity.RESULT_OK, results)
    }

    private fun inspectCatalog() {
        val results = Bundle()
        val app = targetContext.applicationContext as CoolToolApplication
        runBlocking {
            coroutineScope {
                PanelMetric.entries.forEach { metric ->
                    launch {
                        var latest = MetricSample()
                        var ready = false
                        withTimeoutOrNull(12_000) {
                            app.monitor.inspect(metric).collect {
                                latest = it
                                if (it.state == SampleState.Ready) ready = true
                            }
                        }
                        // No readings, device identifiers or protected values in diagnostic output.
                        results.putString(metric.storageKey, "${latest.state}; readySeen=$ready" +
                            if (latest.state != SampleState.Ready) "; ${latest.reason ?: "no reason"}" else "")
                    }
                }
            }
        }
        results.putString("scope", "12-second shared-engine inspection; states only; no active GNSS request")
        finish(Activity.RESULT_OK, results)
    }
}
