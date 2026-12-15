package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertColorTest {
    private val battery = PanelMetric.BatteryLevel
    private val temperature = PanelMetric.CpuTemperature
    private val current = PanelMetric.BatteryCurrent
    private fun number(value: Double) = MetricSample.number(value, 1)

    @Test fun batteryTurnsTheAlertColorAtTenPercentAndBelowOutOfTheBox() {
        val style = PanelAppearance()
        assertEquals(SensorAlert(below = 10.0), style.alert(battery))
        assertEquals(DefaultAlertArgb, style.sensorArgb(battery, number(10.0)))
        assertEquals(DefaultAlertArgb, style.sensorArgb(battery, number(3.0)))
        assertEquals(DefaultSensorArgb, style.sensorArgb(battery, number(11.0)))
        assertEquals(DefaultSensorArgb, style.sensorArgb(battery, null))
        // Turning it off is stored; the default stays unstored.
        val off = style.withAlert(battery, SensorAlert())
        assertEquals(mapOf(battery to SensorAlert()), off.alerts)
        assertEquals(DefaultSensorArgb, off.sensorArgb(battery, number(3.0)))
        assertEquals(style, off.withAlert(battery, SensorAlert(below = 10.0)))
    }

    @Test fun otherSensorsStartOffAndBothThresholdsIncludeTheirValue() {
        val style = PanelAppearance()
        assertTrue(style.alert(temperature).off)
        assertFalse(style.alerting(temperature, number(150.0)))
        val above = style.withAlert(temperature, SensorAlert(above = 60.0))
        assertEquals(DefaultAlertArgb, above.sensorArgb(temperature, number(60.0)))
        assertEquals(DefaultSensorArgb, above.sensorArgb(temperature, number(59.0)))
        // Both directions at once: too cold or too hot.
        val both = style.withAlert(temperature, SensorAlert(below = 25.0, above = 60.0))
        assertTrue(both.alerting(temperature, number(25.0)))
        assertFalse(both.alerting(temperature, number(40.0)))
        assertTrue(both.alerting(temperature, number(61.0)))
        assertEquals(style, both.withAlert(temperature, SensorAlert()))
        // Text sensors have no alerts.
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(alerts = mapOf(PanelMetric.BatteryStatus to SensorAlert(above = 1.0)))
        }
        assertThrows(IllegalArgumentException::class.java) { SensorAlert(below = Double.NaN) }
    }

    @Test fun alertsRoundTrip() {
        val style = PanelAppearance().withAlert(temperature, SensorAlert(below = 25.0, above = 70.0))
            .withAlert(current, SensorAlert(below = 0.0)).withAlert(battery, SensorAlert())
        val profile = PanelProfile("a", "A", content = ProfileContent(style))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
    }

    @Test fun thresholdWheelUsesTheSensorsDetentsOrRoundSteps() {
        assertEquals((0..100).map { it.toDouble() }, alertStops(battery, PlotRange(0.0, 100.0), MetricUnit.Percent))
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0), alertStops(PanelMetric.CellSignal, PlotRange(0.0, 4.0), MetricUnit.Bars))
        val wifi = alertStops(PanelMetric.WifiSignal, WifiRssiRange, MetricUnit.Dbm)
        assertEquals(-100.0, wifi.first(), 0.0)
        assertEquals(-30.0, wifi.last(), 0.0)
        assertEquals(listOf(0.0, 100.0, 200.0), alertStops(PanelMetric.MemoryAvailable, PlotRange(0.0, 8192.0), MetricUnit.MiB).take(3))
    }
}
