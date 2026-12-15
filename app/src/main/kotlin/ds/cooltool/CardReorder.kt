package ds.cooltool

import ds.cooltool.metrics.PanelMetric
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs

/**
 * Gesture-local slots include the lifted card and never follow preview reflow.
 * Using moving neighbors as targets creates a feedback loop with unequal widths.
 */
internal class WrappedDragTargets(val viewport: Rect, private val slots: List<Rect>) {
    fun insertionIndex(point: Offset, current: Int, hysteresis: Float): Int {
        if (slots.isEmpty()) return current
        val lineY = slots.minBy { abs(it.center.y - point.y) }.center.y
        val candidate = slots.indices.filter { slots[it].center.y == lineY }
            .minBy { abs(slots[it].center.x - point.x) }
        val previous = slots.getOrNull(current) ?: return candidate
        val next = slots[candidate]
        // Crossing a visual line depends on Y, not the width of a distant card.
        val improvement = if (previous.center.y != next.center.y)
            abs(previous.center.y - point.y) - abs(next.center.y - point.y)
        else abs(previous.center.x - point.x) - abs(next.center.x - point.x)
        return if (improvement > hysteresis) candidate else current
    }
}

/** Logical destination of the persistent create-row footer, not its UI identity. */
internal fun createRowDestination(rows: List<List<PanelMetric>>): Int =
    if (rows.lastOrNull()?.isEmpty() == true) rows.lastIndex else rows.size

/** Empty logical source slots are not additional drop targets. */
internal fun isCreateRow(rows: List<List<PanelMetric>>, index: Int): Boolean =
    index == rows.lastIndex && rows.getOrNull(index)?.isEmpty() == true

internal fun isVisibleConstructorRow(rows: List<List<PanelMetric>>, index: Int): Boolean =
    rows.getOrNull(index)?.isNotEmpty() == true || isCreateRow(rows, index)

/** Cross the neighbor's midpoint with the leading edge, one neighbor per gesture update. */
internal fun adjacentCardIndex(
    index: Int, lastIndex: Int, center: Float, width: Float, direction: Float,
    previousCenter: Float?, nextCenter: Float?,
): Int = when {
    direction > 0 && index < lastIndex && nextCenter != null && center + width / 2 > nextCenter -> index + 1
    direction < 0 && index > 0 && previousCenter != null && center - width / 2 < previousCenter -> index - 1
    else -> index
}

/** Keep empty source slots during drag; only a committed drop compacts the row list. */
internal fun reorderCardPreview(
    rows: List<List<PanelMetric>>, metric: PanelMetric, targetRow: Int, targetIndex: Int,
): List<List<PanelMetric>> {
    val source = rows.indexOfFirst { metric in it }
    require(source >= 0 && targetRow in rows.indices)
    val next = rows.map { it.toMutableList() }
    next[source].remove(metric)
    require(targetIndex in 0..next[targetRow].size)
    next[targetRow].add(targetIndex, metric)
    return next.map { it.toList() }
}

/**
 * Columns mode: dropping onto another card exchanges the two cards' slots (puzzle-style),
 * always computed from the [original] arrangement so a drag never accumulates shifts.
 * A target past a row's end moves the card to that row's end.
 */
internal fun swapCardPreview(
    original: List<List<PanelMetric>>, metric: PanelMetric, targetRow: Int, targetIndex: Int,
): List<List<PanelMetric>> {
    val sourceRow = original.indexOfFirst { metric in it }
    require(sourceRow >= 0 && targetRow in original.indices && targetIndex >= 0)
    val sourceIndex = original[sourceRow].indexOf(metric)
    if (sourceRow == targetRow && sourceIndex == targetIndex) return original
    val next = original.map { it.toMutableList() }
    val occupant = original[targetRow].getOrNull(targetIndex)
    if (occupant == null) {
        next[sourceRow].removeAt(sourceIndex)
        next[targetRow].add(metric)
    } else {
        next[sourceRow][sourceIndex] = occupant
        next[targetRow][targetIndex] = metric
    }
    return next.map { it.toList() }
}
