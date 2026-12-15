package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PanelColorsTest {
    @Test fun widthsHaveDefaultsAndValidate() {
        val initial = PanelAppearance()
        assertNull(initial.gaugeWidthDp)
        assertTrue(initial.palette.sensors.isEmpty())
        listOf(1, 48).forEach { initial.copy(gaugeWidthDp = it.toFloat()) }
        listOf(0, 49).forEach { assertThrows(IllegalArgumentException::class.java) { initial.copy(gaugeWidthDp = it.toFloat()) } }
    }

    @Test fun colorsAreIndependentAndDoNotChangeSamplingDemand() {
        val initial = PanelAppearance(gauges = setOf(PanelMetric.BatteryLevel))
        val edited = initial.copy(gaugeWidthDp = 32f)
            .withSensorColor(PanelMetric.BatteryLevel, SensorColorChannel.Color, 0xFFFFFFFFL)
            .withSensorColor(PanelMetric.BatteryLevel, SensorColorChannel.Alert, 0xFFFF0000L)
        assertEquals(0xFFFFFFFFL, edited.staticArgb(PanelMetric.BatteryLevel))
        assertEquals(0xFFFF0000L, edited.alertArgb(PanelMetric.BatteryLevel))
        assertEquals(initial.requestedMetrics, edited.requestedMetrics)
        assertEquals(initial.samplingIntervals(SamplingSettings()), edited.samplingIntervals(SamplingSettings()))
        assertTrue(PanelMetric.entries.all { defaultGaugeColor(it) in 0..0xFFFFFF })
    }
}
