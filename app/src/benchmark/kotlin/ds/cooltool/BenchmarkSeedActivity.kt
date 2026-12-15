package ds.cooltool

import android.app.Activity
import android.os.Bundle
import ds.cooltool.metrics.CustomBinding
import ds.cooltool.metrics.CustomRecipe
import ds.cooltool.metrics.CustomSensor
import ds.cooltool.metrics.CustomSourceKind
import ds.cooltool.metrics.MetricUnit
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.ProfileContent
import ds.cooltool.metrics.deleteCustomSensor
import ds.cooltool.metrics.withCustomSensorAdded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Replaces the benchmark sensors of the active profile with `count` new ones of `kind`:
 * `unbound` (long names, no source), `derived` (formulas on five built-ins) or `file`
 * (/proc/meminfo through the worker processes). Prints `CoolToolBenchmarkSeed <nonce>: ok ...` when done.
 * Exists only in the benchmark build type, never in debug or release.
 */
class BenchmarkSeedActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val count = intent.getIntExtra("count", 100).coerceIn(0, 500)
        val kind = intent.getStringExtra("kind") ?: "unbound"
        val nonce = intent.getStringExtra("nonce").orEmpty()
        val store = (application as CoolToolApplication).profileStore
        CoroutineScope(Dispatchers.Main.immediate).launch {
            val result = try {
                store.update { collection ->
                    val active = collection.active
                    collection.edit(active.id, active.revision) { content -> seeded(content, count, kind) }
                }
                "ok $kind $count"
            } catch (error: Exception) {
                "failed ${error.javaClass.simpleName}"
            }
            // System.out reaches logcat, which the measuring script reads; this package is never shipped.
            println("CoolToolBenchmarkSeed $nonce: $result")
            finish()
        }
    }

    private fun seeded(content: ProfileContent, count: Int, kind: String): ProfileContent {
        var next = content.appearance.registry.customSensors.filter { it.title.startsWith(Prefix) }
            .fold(content) { seeded, old -> seeded.deleteCustomSensor(old.id) }
        repeat(count) { index ->
            next = next.copy(appearance = next.appearance.withCustomSensorAdded(sensor(index + 1, kind)))
        }
        return next
    }

    private fun sensor(number: Int, kind: String): CustomSensor {
        val title = "$Prefix long sensor $number with a name that has to scroll"
        return when (kind) {
            "derived" -> CustomSensor(title = title, shortLabel = "B", unit = MetricUnit.Scalar, recipe = CustomRecipe(
                sourceKind = CustomSourceKind.Derived, source = DerivedSources[number % DerivedSources.size],
                pattern = "(-?[0-9.]+)", formula = "x*2"))
            "file" -> CustomRecipe(pattern = "(?m)^MemFree:\\s+(\\d+) kB", formula = "x/1024", decimals = 0).let { recipe ->
                CustomSensor(title = title, shortLabel = "B", unit = MetricUnit.Scalar, recipe = recipe,
                    binding = CustomBinding(recipe.sourceKind, "/proc/meminfo"))
            }
            else -> CustomSensor(title = title, shortLabel = "B", unit = MetricUnit.Scalar)
        }
    }

    private companion object {
        const val Prefix = "Catalog benchmark"
        val DerivedSources = listOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable, PanelMetric.CpuSystem,
            PanelMetric.NetworkRx, PanelMetric.StorageAvailable)
    }
}
