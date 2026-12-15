package ds.cooltool

import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Test

class CardSwapTest {
    private val a = PanelMetric.BatteryLevel
    private val b = PanelMetric.MemoryAvailable
    private val c = PanelMetric.Clock
    private val d = PanelMetric.CpuSystem

    @Test fun neighboursAndCardsInOtherRowsTradePlaces() {
        val rows = listOf(listOf(a, b), listOf(c, d))
        assertEquals(listOf(listOf(b, a), listOf(c, d)), swapCardPreview(rows, a, 0, 1))
        assertEquals(listOf(listOf(d, b), listOf(c, a)), swapCardPreview(rows, a, 1, 1))
        assertEquals(rows, swapCardPreview(rows, a, 0, 0))
    }

    @Test fun anEmptySlotPastARowsEndMovesTheCard() {
        val rows = listOf(listOf(a, b, c), listOf(d))
        assertEquals(listOf(listOf(b, c), listOf(d, a)), swapCardPreview(rows, a, 1, 1))
    }
}
