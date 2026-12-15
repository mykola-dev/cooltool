package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryLevelTest {
    @Test
    fun decodesNonPercentScaleAndRoundsToWholePercent() {
        assertEquals(BatteryLevel.Ready(75), decodeBatteryLevel(BatteryFrame(6, 8)))
        assertEquals(BatteryLevel.Ready(67), decodeBatteryLevel(BatteryFrame(2, 3)))
        assertEquals(BatteryLevel.Ready(100), decodeBatteryLevel(BatteryFrame(Int.MAX_VALUE, Int.MAX_VALUE)))
    }

    @Test
    fun realZeroIsNotMissingData() {
        assertEquals(BatteryLevel.Ready(0), decodeBatteryLevel(BatteryFrame(0, 100)))
    }

    @Test
    fun missingOrInvalidValuesAreUnavailable() {
        listOf(
            BatteryFrame(null, 100),
            BatteryFrame(6, null),
            BatteryFrame(6, 0),
            BatteryFrame(0, -1),
            BatteryFrame(-1, 100),
            BatteryFrame(101, 100),
        ).forEach { assertEquals(BatteryLevel.Unavailable, decodeBatteryLevel(it)) }
    }
}
