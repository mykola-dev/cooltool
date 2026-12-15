package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPositionTest {
    @Test
    fun nudgeAccumulatesSubpixelsAndClampsToTravel() {
        val travel = PositionTravel.within(400.0, 800.0, 200.0, 50.0)
        val nudged = PanelPosition.TopRight.move(-1.0, 1.0, travel)
        assertEquals(0.995, nudged.x, 1e-10)
        assertEquals(1.0 / 750, nudged.y, 1e-10)
        assertEquals(PanelPosition.of(0.0, 1.0), nudged.move(-900.0, 900.0, travel))
    }

    @Test
    fun oversizedPanelHasZeroTravelAndInvalidFractionsUseDefaults() {
        val travel = PositionTravel.within(90.0, 40.0, 100.0, 50.0)
        assertEquals(PositionTravel(0.0, 0.0), travel)
        assertEquals(PanelPosition.TopRight, PanelPosition.of(Double.NaN, Double.POSITIVE_INFINITY))
        assertEquals(PanelPosition.TopRight, PanelPosition.TopRight.move(-24.0, 24.0, travel))
    }

    @Test
    fun joystickHasDeadZoneUnitDiskAndFrameTimeCap() {
        assertEquals(PositionVector.Zero, PositionVector(0.12, 0.0).displacement(0.02))
        assertEquals(PositionVector(48.0, 0.0), PositionVector(2.0, 0.0).displacement(1.0))
        assertEquals(0.6, PositionVector(3.0, 4.0).unitDisk().x, 1e-10)
        assertEquals(0.8, PositionVector(3.0, 4.0).unitDisk().y, 1e-10)
        assertEquals(PositionVector(0.0, 9.6), PositionVector(0.0, 1.0).displacement(0.01))
    }

    @Test
    fun joystickKeepsFineControlSpeedAndEasesTheEdgeBoostFromThreeToTwo() {
        // Relative to the original 240 dp/s quadratic response: unchanged lower
        // half, then 2.5x the first curve trial at 75% and 2x at the edge.
        for ((radius, expectedGain) in listOf(0.2 to 2.256, 0.5 to 3.075, 0.75 to 3.578125, 1.0 to 4.0)) {
            val oldDistance = 240 * Math.pow((radius - 0.12) / 0.88, 2.0) * 0.01
            assertEquals(expectedGain, PositionVector(radius, 0.0).displacement(0.01).x / oldDistance, 1e-10)
        }
        var previous = 0.0
        for (step in 121..1000) {
            val distance = PositionVector(step / 1000.0, 0.0).displacement(0.01).x
            assertTrue(distance > previous)
            previous = distance
        }
    }

    @Test
    fun joystickCurvePreservesDirectionFrameRateIndependenceAndImmediateStop() {
        val diagonal = PositionVector(-0.6, 0.8).displacement(0.01)
        assertEquals(-5.76, diagonal.x, 1e-10)
        assertEquals(7.68, diagonal.y, 1e-10)
        val vector = PositionVector(0.3, -0.4)
        val short = vector.displacement(0.01)
        val long = vector.displacement(0.03)
        assertEquals(short.x * 3, long.x, 1e-10)
        assertEquals(short.y * 3, long.y, 1e-10)
        assertEquals(PositionVector.Zero, PositionVector.Zero.displacement(0.01))
        assertEquals(PositionVector.Zero, vector.displacement(Double.NaN))
        assertEquals(PositionVector.Zero, PositionVector(Double.POSITIVE_INFINITY, 1.0).displacement(0.01))
    }
}
