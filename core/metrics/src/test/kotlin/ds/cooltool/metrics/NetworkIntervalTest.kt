package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class NetworkIntervalTest {
    private val web = CustomPresets.BitcoinUsd.sensor()
    private val slow = CustomPresets.KyivTemperature.sensor()
    private val home = CustomSensor(title = "Door", shortLabel = "DR", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(sourceKind = CustomSourceKind.HomeAssistant, pattern = "(?s)^.*$"),
        binding = CustomBinding(CustomSourceKind.HomeAssistant, "sensor.door"))
    private val file = CustomPresets.SwapFree.sensor()
    private val registry = SensorRegistry(listOf(web, slow, home, file))

    @Test fun globalMeansTheNetworkIntervalForNetworkSensorsOnly() {
        val settings = SamplingSettings(globalMillis = 2_000, networkMillis = 10_000,
            overrides = mapOf(slow.id to RefreshRate.Custom(3_600_000)))
        assertEquals(10_000L, settings.effectiveMillis(web.id, registry))
        assertEquals(10_000L, settings.effectiveMillis(home.id, registry))
        assertEquals(3_600_000L, settings.effectiveMillis(slow.id, registry))
        assertEquals(2_000L, settings.effectiveMillis(file.id, registry))
        assertEquals(2_000L, settings.effectiveMillis(PanelMetric.BatteryLevel, registry))
        assertEquals(60_000L, SamplingSettings().networkMillis)
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(networkMillis = 999) }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(networkMillis = 3_600_001) }
    }

    @Test fun itIsStoredWithTheProfile() {
        val profile = PanelProfile("one", "One", content = ProfileContent(sampling = SamplingSettings(networkMillis = 1_800_000)))
        assertEquals(1_800_000L, ProfileCodec.decode(ProfileCodec.export(profile)).content.sampling.networkMillis)
    }

    @Test fun schema45SixtySecondNetworkSensorsFollowTheNewInterval() {
        val minute = RefreshRate.Custom(60_000)
        val style = listOf(web, slow, home, file).fold(PanelAppearance.fresh()) { next, sensor -> next.withCustomSensorAdded(sensor) }
        val profile = PanelProfile("one", "One", content = ProfileContent(style, SamplingSettings(overrides = mapOf(
            web.id to minute, slow.id to RefreshRate.Custom(600_000), home.id to minute, file.id to minute,
            PanelMetric.Clock to minute))))
        val root = Json.parseToJsonElement(ProfileCodec.export(profile)).jsonObject
        val old = root.getValue("profile").jsonObject
        val sampling = JsonObject(old.getValue("sampling").jsonObject - "networkMillis")
        val upgraded = ProfileCodec.decode(JsonObject(root + mapOf("schemaVersion" to JsonPrimitive(45),
            "profile" to JsonObject(old + ("sampling" to sampling)))).toString()).content.sampling
        assertEquals(60_000L, upgraded.networkMillis)
        assertEquals(mapOf(slow.id to RefreshRate.Custom(600_000), file.id to minute, PanelMetric.Clock to minute), upgraded.overrides)
    }
}
