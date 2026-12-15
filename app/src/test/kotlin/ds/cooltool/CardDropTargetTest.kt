package ds.cooltool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.*
import org.junit.Test

class CardDropTargetTest {
    private val moving = PanelMetric.BatteryLevel
    private val other = PanelMetric.BatteryVoltage
    private val footer = Rect(0f, 100f, 200f, 132f)
    private val pointer = Offset(80f, 116f)
    private val original = listOf(listOf(other, moving), emptyList())

    private class Gesture(var rows: List<List<PanelMetric>>, val metric: PanelMetric) {
        var created: CreatedRowTarget? = null
        var hovered: Int? = null

        fun move(point: Offset, footer: Rect, bounds: Map<Int, Rect> = emptyMap(), trash: Rect? = null) {
            val result = resolveCardDropTarget(rows, metric, point, bounds, footer, trash, created)
            created = result.created
            hovered = result.row
            val target = result.row ?: return
            if (rows.getOrNull(target)?.contains(metric) == true) return
            if (target == rows.size) rows = rows + listOf(emptyList())
            rows = reorderCardPreview(rows, metric, target, rows[target].size)
        }
    }

    @Test fun stationaryPointerCreatesExactlyOneRowBeforeFooterHasRelayout() {
        val gesture = Gesture(original, moving)
        gesture.move(pointer, footer)
        // Old code routed these events to a NEW destination each time because
        // the footer still covered the pointer but the preview had gained a row.
        repeat(120) { gesture.move(pointer, footer) }
        assertEquals(listOf(listOf(other), listOf(moving)), gesture.rows)
        assertEquals(1, gesture.hovered)
        assertEquals(1, gesture.created?.row)
    }

    @Test fun animationAndPointerJitterCannotUndoOrRepeatCreation() {
        val gesture = Gesture(original, moving)
        gesture.move(pointer, footer)
        repeat(120) { frame ->
            val height = (frame % 49).toFloat()
            gesture.move(pointer + Offset(if (frame % 2 == 0) 1f else -1f, 0f),
                footer.translate(Offset(0f, height)),
                mapOf(0 to Rect(0f, 0f, 200f, 96f), 1 to Rect(0f, 100f, 200f, 100f + height)))
            assertEquals(listOf(listOf(other), listOf(moving)), gesture.rows)
            assertEquals(1, gesture.hovered)
        }
        // Deliberately follow the moving footer: do not spawn empty row slots.
        gesture.move(Offset(80f, 164f), footer.translate(Offset(0f, 48f)))
        assertEquals(2, gesture.rows.size)
        assertEquals(1, gesture.hovered)
    }

    @Test fun singletonSourceCollapseDoesNotCreateAnUnboundedChainOfRows() {
        val gesture = Gesture(listOf(listOf(other), listOf(moving), emptyList()), moving)
        gesture.move(pointer, footer)
        repeat(240) { gesture.move(pointer, footer) }
        assertEquals(listOf(listOf(other), emptyList(), listOf(moving)), gesture.rows)
        assertEquals(listOf(listOf(other), listOf(moving)), gesture.rows.filter { it.isNotEmpty() })
        assertEquals(2, gesture.created?.row)
    }

    @Test fun returningToExistingRowReleasesLatchAndAllowsAnotherCreation() {
        val gesture = Gesture(original, moving)
        gesture.move(pointer, footer)
        gesture.move(Offset(80f, 40f), footer,
            mapOf(0 to Rect(0f, 0f, 200f, 96f)))
        assertNull(gesture.created)
        assertEquals(0, gesture.hovered)
        assertEquals(listOf(listOf(other, moving), emptyList()), gesture.rows)
        gesture.move(pointer, footer)
        assertEquals(1, gesture.created?.row)
        assertEquals(listOf(listOf(other), listOf(moving)), gesture.rows)
    }

    @Test fun trashAndLeavingRegionStillClearDropEligibility() {
        val gesture = Gesture(original, moving)
        gesture.move(pointer, footer)
        gesture.move(Offset(220f, 116f), footer, trash = Rect(204f, 100f, 244f, 132f))
        assertNull(gesture.hovered)
        assertNull(gesture.created)
        gesture.move(pointer, footer)
        gesture.move(Offset(-50f, -50f), footer)
        assertNull(gesture.hovered)
        assertNull(gesture.created)
    }

    @Test fun wideCardUsesTheFingerForTrashInsteadOfItsCenter() {
        val trash = Rect(200f, 0f, 248f, 48f)
        val cardCenter = Offset(380f, 24f)
        val rows = mapOf(0 to Rect(0f, 0f, 500f, 96f))
        val target = resolveCardDropTarget(original, moving, cardCenter, rows, null, trash, null,
            pointer = Offset(224f, 24f), trashPadding = 32f)
        assertNull(target.row)
        // A wide card may cover the trash while the finger is still well outside it.
        assertEquals(0, resolveCardDropTarget(original, moving, trash.center, rows, null, trash, null,
            pointer = Offset(100f, 24f), trashPadding = 32f).row)
    }

    @Test fun trashHasHalfVerticalReachAndTakesPriorityOverRows() {
        val trash = Rect(200f, 100f, 248f, 148f)
        val nearby = listOf(Offset(169f, 124f), Offset(279f, 124f),
            Offset(224f, 85f), Offset(224f, 163f))
        for (point in nearby) {
            assertTrue(isOverCardTrash(point, trash, 32f))
            assertNull(resolveCardDropTarget(original, moving, point,
                mapOf(0 to Rect(0f, 0f, 500f, 300f)), null, trash, null,
                pointer = point, trashPadding = 32f).row)
        }
        assertFalse(isOverCardTrash(Offset(167f, 124f), trash, 32f))
        for (point in listOf(Offset(224f, 83f), Offset(224f, 165f),
            Offset(169f, 83f), Offset(279f, 165f), Offset(224f, 69f), Offset(224f, 179f))) {
            assertFalse(isOverCardTrash(point, trash, 32f))
            assertEquals(0, resolveCardDropTarget(original, moving, point,
                mapOf(0 to Rect(0f, 0f, 500f, 300f)), null, trash, null,
                pointer = point, trashPadding = 32f).row)
        }
        assertFalse(isOverCardTrash(trash.center, null, 32f))
    }
}
