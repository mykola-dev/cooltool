package ds.cooltool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalStopsTest {
    @Test
    fun stopsCoverTheApprovedRangeAndKeepOffGridValues() {
        val stops = intervalStops(2_000)
        assertEquals(250L, stops.first())
        assertEquals(600_000L, stops.last())
        assertTrue(stops.all { it in 250L..600_000L })
        assertEquals(stops, intervalStops(86_400_000))
        assertTrue(1_700L in intervalStops(1_700))
        val network = intervalStops(60_000, 3_600_000)
        assertEquals(stops, network.filter { it <= 600_000 })
        assertEquals(3_600_000L, network.last())
        assertEquals(stops.sorted(), stops)
        assertEquals(stops.size, intervalStops(2_000).distinct().size)
    }

    @Test
    fun formatsSecondsMinutesAndHours() {
        assertEquals("0.25 s", formatInterval(250))
        assertEquals("2 s", formatInterval(2_000))
        assertEquals("7.5 s", formatInterval(7_500))
        assertEquals("1.5 min", formatInterval(90_000))
        assertEquals("10 min", formatInterval(600_000))
        assertEquals("1 h", formatInterval(3_600_000))
        assertEquals("2 h", formatInterval(7_200_000))
        assertEquals("12 h", formatInterval(43_200_000))
        assertEquals("24 h", formatInterval(86_400_000))
    }
}
