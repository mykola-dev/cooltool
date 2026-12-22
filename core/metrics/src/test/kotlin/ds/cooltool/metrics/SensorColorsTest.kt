package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SensorColorsTest {
    private val cpu = PanelMetric.CpuSystem
    private val battery = PanelMetric.BatteryLevel
    private fun PanelAppearance.own(metric: PanelMetric) = sensorColorOverride(metric, SensorColorChannel.Color)

    @Test fun everySensorHasAFixedColorThatIsNotTheAlertRed() {
        PanelMetric.entries.forEach {
            assertEquals(initialSensorArgb(it), initialSensorArgb(it))
            assertNotEquals(it.storageKey, DefaultAlertArgb, initialSensorArgb(it))
        }
        // The ambient sensor is rare, so notifications may share its color; the rest are distinct.
        assertEquals(PanelMetric.entries.size - 1, PanelMetric.entries.map { initialSensorArgb(it) }.distinct().size)
        CustomPresets.all.forEach {
            assertEquals(it.key, initialSensorArgb(PanelMetric.newCustom(), it.key), initialSensorArgb(PanelMetric.newCustom(), it.key))
        }
        val custom = PanelMetric.newCustom()
        assertEquals(initialSensorArgb(custom), initialSensorArgb(PanelMetric.fromStorageKey(custom.storageKey)))
    }

    @Test fun colorsAreStoredOnceAndAResetSurvivesPlacementAndSaving() {
        val fresh = PanelAppearance.fresh().withInitialSensorColors()
        PanelMetric.entries.forEach { assertEquals(initialSensorArgb(it), fresh.own(it)) }
        val reset = fresh.withSensorColor(cpu, SensorColorChannel.Color, null).withVisibility(cpu, true).withGauge(cpu, true)
        assertNull(reset.own(cpu))
        val profile = PanelProfile("one", "One", content = ProfileContent(reset))
        assertNull(ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance.own(cpu))
    }

    @Test fun aNewCustomSensorIsColoredInEveryProfile() {
        val sensor = CustomPresets.BitcoinUsd.sensor()
        val added = PanelAppearance().withCustomSensorAdded(sensor)
        val expected = initialSensorArgb(sensor.id, sensor.preset)
        assertEquals(expected, added.own(sensor.id))
        assertEquals(expected, ProfileContent().withCustomLibrary(added.customLibrary()).appearance.own(sensor.id))
    }

    @Test fun schema44ColorsOnlyUnplacedSensorsWithoutTheirOwn() {
        val red = 0xFFFF0000L
        val style = PanelAppearance(visibleMetrics = setOf(battery), charts = listOf(ChartLane(ChartSource.Equalizer)),
            palette = PanelPalette(sensors = mapOf(cpu to SensorPalette(text = red),
                PanelMetric.MemoryAvailable to SensorPalette(alert = red))))
        val root = Json.parseToJsonElement(ProfileCodec.export(PanelProfile("one", "One", content = ProfileContent(style)))).jsonObject
        val upgraded = ProfileCodec.decode(JsonObject(root + ("schemaVersion" to JsonPrimitive(44))).toString()).content.appearance
        assertNull(upgraded.own(battery))
        assertNull(upgraded.own(PanelMetric.Audio))
        assertEquals(red, upgraded.own(cpu))
        assertEquals(SensorPalette(initialSensorArgb(PanelMetric.MemoryAvailable), red),
            upgraded.palette.sensors[PanelMetric.MemoryAvailable])
        assertEquals(initialSensorArgb(PanelMetric.Clock), upgraded.own(PanelMetric.Clock))
    }

    @Test fun bundledProfilesGiveUnplacedSensorsTheirFixedColor() {
        DefaultProfiles.load().profiles.forEach { profile ->
            val style = profile.content.appearance
            val placed = style.visibleMetrics + style.gauges + style.charts.map { it.metric ?: PanelMetric.Audio }
            (style.registry.ids - placed).forEach {
                assertEquals("${profile.name} ${it.storageKey}", initialSensorArgb(it, style.registry.customSensor(it)?.preset), style.own(it))
            }
        }
    }
}
