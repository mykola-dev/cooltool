package ds.cooltool.metrics

import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Test

class PanelAppearanceTest {
    @Test
    fun acceptsAnUnplacedPanelButRejectsInvalidSizes() {
        assertEquals(emptySet<PanelMetric>(), PanelAppearance(visibleMetrics = emptySet()).requestedMetrics)
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textSp = 0f) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textSp = 65f) }
    }

    @Test
    fun anyMetricCanBeTheLastVisibleRowAndDefaultsStayCompact() {
        assertEquals(setOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable), PanelAppearance().visibleMetrics)
        PanelMetric.entries.forEach {
            val single = PanelAppearance(visibleMetrics = setOf(it))
            assertEquals(setOf(it), single.visibleMetrics)
            assertEquals(emptySet<PanelMetric>(), single.withVisibility(it, false).requestedMetrics)
        }
    }

    @Test fun unplacedPanelRoundTripsWithoutFallback() {
        val content = ProfileContent(appearance = PanelAppearance(visibleMetrics = emptySet()))
        val profile = PanelProfile("one", "Unplaced", content = content)
        val document = ProfileCodec.export(profile)
        assertEquals(content, ProfileCodec.decode(document).content)
        val collection = ProfileCollection("one", listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }
}
