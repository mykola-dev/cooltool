package ds.cooltool

import android.app.Instrumentation
import android.os.Bundle
import ds.cooltool.metrics.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Public market-data smoke check through the existing custom HTTP reader and shared monitor. */
object BitcoinPresetProbe {
    fun run(instrumentation: Instrumentation): Bundle = runBlocking {
        val graph = instrumentation.targetContext.applicationContext as CoolToolApplication
        val profiles = graph.profileStore.profiles.first()
        check(profiles.profiles.all { profile ->
            profile.content.appearance.registry.customSensors.count { it.preset == "bitcoin-usd" } == 1
        }) { "Bitcoin preset did not reach every existing profile exactly once" }
        val sensor = profiles.active.content.appearance.registry.customSensors.single { it.preset == "bitcoin-usd" }
        check(sensor.recipe == CustomPresets.BitcoinUsd.recipe)
        check(sensor.binding == CustomPresets.BitcoinUsd.sensor().binding)
        check(sensor.id !in profiles.active.content.appearance.requestedMetrics)
        check(profiles.active.content.sampling.selection(sensor.id) == RefreshRate.Custom(60_000))
        val sample = withTimeout(75_000) {
            graph.monitor.inspect(sensor.id).first { it.state != SampleState.Waiting }
        }
        check(sample.state == SampleState.Ready) { "HTTP acquisition failed: ${sample.brief}; ${sample.reason}" }
        val label = (sample.value as? MetricValue.Label)?.text ?: error("Expected a text reading")
        check(Regex("[0-9]+k").matches(label)) { "Expected whole thousands and k suffix" }
        check(sample.sampledAtMillis != null)
        Bundle().apply {
            putString("seeding", "one Bitcoin preset per existing profile; no automatic panel placement")
            putString("network", "live Kraken BTC/USD through ordinary custom HTTP acquisition")
            putString("format", "regex-only whole-thousands reading: $label")
        }
    }
}
