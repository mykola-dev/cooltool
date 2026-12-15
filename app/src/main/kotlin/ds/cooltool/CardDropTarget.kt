package ds.cooltool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import ds.cooltool.metrics.PanelMetric
import androidx.compose.ui.unit.dp

internal val CardTrashHitPadding = 32.dp

/** Follow the finger with full horizontal reach and half as much vertical reach. */
internal fun isOverCardTrash(pointer: Offset, bounds: Rect?, padding: Float): Boolean =
    bounds?.let {
        Rect(it.left - padding, it.top - padding / 2, it.right + padding, it.bottom + padding / 2).contains(pointer)
    } == true

/** One footer entry creates one logical row, even while the footer moves. */
internal data class CreatedRowTarget(val row: Int, val entryBounds: Rect)

internal data class CardDropTarget(val row: Int?, val created: CreatedRowTarget? = null)

/** Pure routing shared by pointer updates and drag-edge scrolling. */
internal fun resolveCardDropTarget(
    rows: List<List<PanelMetric>>,
    metric: PanelMetric,
    center: Offset,
    rowBounds: Map<Int, Rect>,
    createBounds: Rect?,
    trashBounds: Rect?,
    created: CreatedRowTarget?,
    pointer: Offset = center,
    trashPadding: Float = 0f,
): CardDropTarget {
    if (isOverCardTrash(pointer, trashBounds, trashPadding)) return CardDropTarget(null)

    // Geometry is animated; it must not be mistaken for another footer entry.
    // Retain the destination through initial zero-height layout, pointer jitter,
    // and travel from the old footer position through the new row to the footer.
    if (created != null && rows.getOrNull(created.row)?.contains(metric) == true &&
        (created.entryBounds.contains(center) ||
            rowBounds[created.row]?.contains(center) == true ||
            createBounds?.contains(center) == true)) {
        return CardDropTarget(created.row, created)
    }

    if (createBounds?.contains(center) == true) {
        val destination = createRowDestination(rows)
        return CardDropTarget(destination, CreatedRowTarget(destination, createBounds))
    }

    return CardDropTarget(rowBounds.entries.firstOrNull { (index, bounds) ->
        rows.getOrNull(index)?.isNotEmpty() == true && bounds.contains(center)
    }?.key)
}
