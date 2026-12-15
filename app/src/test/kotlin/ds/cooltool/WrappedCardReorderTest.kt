package ds.cooltool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.*
import org.junit.Test

class WrappedCardReorderTest {
    private val targets = WrappedDragTargets(Rect(0f, 0f, 240f, 100f), listOf(
        Rect(0f, 0f, 120f, 48f), Rect(124f, 0f, 164f, 48f),
        Rect(0f, 52f, 80f, 100f), Rect(84f, 52f, 240f, 100f)))

    @Test fun unequalWidthsUseFrozenSlotsIncludingTheSourcePlaceholder() {
        assertEquals(0, targets.insertionIndex(Offset(60f, 24f), 0, 8f))
        assertEquals(1, targets.insertionIndex(Offset(144f, 24f), 0, 8f))
        assertEquals(2, targets.insertionIndex(Offset(40f, 76f), 1, 8f))
        assertEquals(3, targets.insertionIndex(Offset(210f, 76f), 2, 8f))
    }

    @Test fun stationaryPointerAndBoundaryJitterCannotOscillateAfterReflow() {
        var index = targets.insertionIndex(Offset(130f, 24f), 0, 8f)
        assertEquals(1, index)
        repeat(1000) {
            index = targets.insertionIndex(Offset(130f, 24f), index, 8f)
            assertEquals(1, index)
        }
        // Midpoint of the original slot centers is x=102; dead band is ±4 px.
        repeat(1000) {
            index = targets.insertionIndex(Offset(if (it % 2 == 0) 100f else 104f, 24f), index, 8f)
            assertEquals(1, index)
        }
        assertEquals(0, targets.insertionIndex(Offset(90f, 24f), index, 8f))
    }

    @Test fun deliberateReversalsAndCrossLineMovesKeepOneLogicalSequence() {
        val order = listOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable,
            PanelMetric.CpuSystem, PanelMetric.BatteryTemperature)
        val moving = order[0]
        var preview = listOf(order)
        var index = 0
        repeat(100) {
            listOf(Offset(144f, 24f), Offset(200f, 76f), Offset(40f, 76f), Offset(60f, 24f))
                .zip(listOf(1, 3, 2, 0)).forEach { (point, expected) ->
                    index = targets.insertionIndex(point, index, 8f)
                    assertEquals(expected, index)
                    preview = reorderCardPreview(preview, moving, 0, index)
                    assertEquals(1, preview.size)
                    assertEquals(order.toSet(), preview.single().toSet())
                    assertEquals(moving, preview.single()[expected])
                }
        }
        assertEquals(order, preview.single())
    }

    @Test fun crossingLinesUsesVerticalDistanceNotDistantCardWidth() {
        assertEquals(2, targets.insertionIndex(Offset(40f, 76f), 1, 8f))
        assertEquals(1, targets.insertionIndex(Offset(144f, 24f), 2, 8f))
        assertEquals(1, targets.insertionIndex(Offset(144f, 50f), 1, 8f))
        assertEquals(2, targets.insertionIndex(Offset(40f, 50f), 2, 8f))
    }
}
