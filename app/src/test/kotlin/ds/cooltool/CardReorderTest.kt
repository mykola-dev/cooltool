package ds.cooltool

import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.*
import org.junit.Test

class CardReorderTest {
    @Test fun neighborMovesOnlyAfterHalfCardCrossingAndInDragDirection() {
        assertEquals(0, adjacentCardIndex(0, 2, 127f, 120f, 1f, null, 188f))
        assertEquals(1, adjacentCardIndex(0, 2, 129f, 120f, 1f, null, 188f))
        assertEquals(0, adjacentCardIndex(0, 2, 129f, 120f, -1f, null, 188f))
        assertEquals(1, adjacentCardIndex(1, 2, 125f, 120f, -1f, 64f, 312f))
        assertEquals(0, adjacentCardIndex(1, 2, 123f, 120f, -1f, 64f, 312f))
        assertEquals(1, adjacentCardIndex(0, 2, 999f, 120f, 1f, null, 188f))
    }

    @Test fun missingOrUnsettledNeighborDoesNotCauseAJump() {
        assertEquals(0, adjacentCardIndex(0, 2, 999f, 120f, 1f, null, null))
        assertEquals(2, adjacentCardIndex(2, 2, 999f, 120f, 1f, 188f, null))
        assertEquals(1, adjacentCardIndex(1, 2, 999f, 120f, 0f, 64f, 312f))
    }

    @Test fun previewReordersLocallyWithoutMutatingOriginalAndKeepsEmptySourceRow() {
        val a = PanelMetric.BatteryLevel
        val b = PanelMetric.MemoryAvailable
        val original = listOf(listOf(a, b), emptyList())
        val adjacent = reorderCardPreview(original, a, 0, 1)
        assertEquals(listOf(listOf(b, a), emptyList<PanelMetric>()), adjacent)
        val crossRow = reorderCardPreview(adjacent, a, 1, 0)
        assertEquals(listOf(listOf(b), listOf(a)), crossRow)
        assertEquals(listOf(emptyList<PanelMetric>(), listOf(a, b)), reorderCardPreview(crossRow, b, 1, 1))
        assertEquals(listOf(listOf(a, b), emptyList<PanelMetric>()), original)
    }
}
