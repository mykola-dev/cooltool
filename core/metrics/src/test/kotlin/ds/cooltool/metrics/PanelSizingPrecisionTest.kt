package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PanelSizingPrecisionTest {
    @Test fun autoFitsContentAndExplicitDimensionsIncludeOnePixelAndChartOnly() {
        assertEquals(72, panelDimension(0, 72, 1, 1080))
        assertEquals(24, panelDimension(0, 24, 1, 1080))
        assertEquals(1, panelDimension(1, 72, 1, 1080))
        assertEquals(120, panelDimension(120, 72, 1, 1080))
        assertEquals(1080, panelDimension(2000, 72, 1, 1080))
    }

    @Test fun halfUnitsRoundTripLocallyAndPortablyAndRejectOldSchema() {
        val appearance = PanelAppearance(textSp = 12.5f, gaugeWidthDp = 8.5f,
            gaugeSpacingDp = 1.5f, chartBarWidthDp = 2.5f, cornerRadiusDp = .5f,
            gaugeWidths = mapOf(PanelMetric.BatteryLevel to 3.5f))
        val profile = PanelProfile("half", "Half", content = ProfileContent(appearance))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val exported = ProfileCodec.export(profile)
        assertEquals(profile.content, ProfileCodec.decode(exported).content)
    }

    @Test fun offGridAndNonFiniteDimensionsFailClosed() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, 1.25f).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textSp = value) }
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(gaugeWidthDp = value) }
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(gaugeSpacingDp = value) }
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(chartBarWidthDp = value) }
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(cornerRadiusDp = value) }
        }
    }
}
