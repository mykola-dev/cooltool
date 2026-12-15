package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryDetailsTest {
    @Test
    fun convertsAndroidUnitsAndKeepsFieldsIndependent() {
        val details = decodeBatteryDetails(BatteryFrame(null, null, 327, 4123, 2))
        assertEquals(Reading.Ready(32.7), details.temperatureCelsius)
        assertEquals(Reading.Ready(4.123), details.voltageVolts)
        assertEquals(Reading.Ready(ChargingState.Charging), details.charging)
    }

    @Test
    fun missingFieldsAndUnknownStatusAreUnavailableNotZero() {
        assertEquals(
            BatteryDetails(Reading.Unavailable, Reading.Unavailable, Reading.Unavailable),
            decodeBatteryDetails(BatteryFrame(50, 100)),
        )
        listOf(null, 0, 1, 6, -1).forEach {
            assertEquals(Reading.Unavailable, decodeBatteryDetails(BatteryFrame(50, 100, status = it)).charging)
        }
        listOf(0, -1).forEach {
            assertEquals(
                Reading.Unavailable,
                decodeBatteryDetails(BatteryFrame(50, 100, voltageMillivolts = it)).voltageVolts,
            )
        }
    }

    @Test
    fun zeroAndNegativeTemperaturesAreMeasurements() {
        assertEquals(Reading.Ready(0.0), decodeBatteryDetails(BatteryFrame(1, 2, 0)).temperatureCelsius)
        assertEquals(Reading.Ready(-5.5), decodeBatteryDetails(BatteryFrame(1, 2, -55)).temperatureCelsius)
    }

    @Test
    fun mapsEveryDocumentedChargingState() {
        listOf(ChargingState.Charging, ChargingState.Discharging, ChargingState.NotCharging, ChargingState.Full)
            .forEachIndexed { index, state ->
                assertEquals(
                    Reading.Ready(state),
                    decodeBatteryDetails(BatteryFrame(1, 2, status = index + 2)).charging,
                )
            }
    }
}
