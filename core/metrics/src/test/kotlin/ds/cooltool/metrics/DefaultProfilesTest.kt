package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultProfilesTest {
    private val defaults = DefaultProfiles.load()

    @Test
    fun coolToolIsFirstAndActive() {
        assertEquals("cooltool", defaults.activeId)
        assertEquals("cooltool", defaults.profiles.first().id)
        assertEquals(8, defaults.profiles.size)
    }

    @Test
    fun onlyPlacedSensorsAreSwitchedOn() {
        defaults.profiles.forEach { profile ->
            val style = profile.content.appearance
            val placed = style.visibleMetrics + style.gauges + style.charts.map { it.metric ?: PanelMetric.Audio }
            val on = style.listedSensors.filterNot { it in style.disabledMetrics }.toSet()
            assertEquals(profile.name, placed.filter { it in style.listedSensors }.toSet(), on)
        }
    }

    @Test
    fun theLibraryHoldsOnlyPresetsWithoutPrivateSources() {
        val sensors = defaults.customLibrary.sensors
        assertTrue(sensors.isNotEmpty())
        sensors.forEach {
            assertTrue(it.title, it.preset != null)
            assertTrue(it.title, it.binding?.kind != CustomSourceKind.HomeAssistant)
        }
        assertEquals(1, sensors.count { it.preset == CustomPresets.BitcoinUsd.key })
    }

    @Test
    fun theBundledDocumentIsInTheCurrentSchema() {
        val text = checkNotNull(DefaultProfiles::class.java.getResourceAsStream("/ds/cooltool/metrics/default-profiles.json"))
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertTrue(text.contains("\"schemaVersion\": ${ProfileCodec.CurrentVersion},"))
    }

    @Test
    fun itSurvivesARoundTrip() {
        assertEquals(defaults, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(defaults)))
    }
}
