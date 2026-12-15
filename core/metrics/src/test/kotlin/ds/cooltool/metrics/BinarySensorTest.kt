package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

/** Charging status is the one two-state sensor: a text value with a yes/no flag for its colors. */
class BinarySensorTest {
    private val metric = PanelMetric.BatteryStatus

    @Test fun onlyChargingStatusIsTwoStateAndRetiredChargingIsDroppedOnImport() {
        assertTrue(MetricCatalog[metric].twoState)
        assertEquals(listOf(metric), PanelMetric.entries.filter { MetricCatalog[it].twoState })
    }

    @Test fun positiveFlagIsNotTextTruthinessAndMissingStatesHaveNoFlag() {
        assertEquals(true, MetricSample.label("Charging", 1, positive = true).binaryValue())
        assertEquals(false, MetricSample.label("Full", 1, positive = false).binaryValue())
        assertNull(MetricSample.label("true", 1).binaryValue())
        SampleState.entries.filter { !it.hasReading }.forEach {
            assertNull(MetricSample.label("Charging", 1, positive = true).copy(state = it).binaryValue())
        }
        // A late reading still has its flag, like a ready one.
        assertEquals(true, MetricSample.label("Charging", 1, positive = true).copy(state = SampleState.Stale).binaryValue())
        assertNull(MetricSample.label("Charging", 1, positive = true).plotValue())
    }

    @Test fun chargingStatusHasOneColorWhateverItsState() {
        val style = PanelAppearance(palette = PanelPalette(text = 0xFF123456L, alert = 0L))
        val yes = MetricSample.label("Charging", 1, positive = true)
        val no = MetricSample.label("Full", 1, positive = false)
        assertEquals(0xFF123456L, style.sensorArgb(metric, yes))
        assertEquals(0xFF123456L, style.sensorArgb(metric, no))
        val local = style.withSensorColor(metric, SensorColorChannel.Color, 0xFFFF0000L)
        assertEquals(0xFFFF0000L, local.sensorArgb(metric, no))
        assertEquals(0xFFFF0000L, local.sensorArgb(metric, yes))
        assertEquals(style, local.withSensorColor(metric, SensorColorChannel.Color, null))
    }

    @Test fun alertColorFollowsThePanelDefaultUntilTheSensorOverridesIt() {
        val current = PanelMetric.BatteryCurrent
        assertEquals(DefaultAlertArgb, PanelAppearance().alertArgb(current))
        assertEquals(HsvColor(0f, .85f, 1f).argb(), DefaultAlertArgb)
        val style = PanelAppearance(palette = PanelPalette(alert = 0xFFFF0000L))
        assertEquals(0xFFFF0000L, style.alertArgb(current))
        val local = style.withSensorColor(current, SensorColorChannel.Alert, 0xFF0000FFL)
        assertEquals(0xFF0000FFL, local.alertArgb(current))
    }
}
