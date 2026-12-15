package ds.cooltool

/** Every Columns row uses this same extent, including blank trailing cells. */
internal fun columnContentWidth(widths: List<Float>, gap: Float): Float =
    widths.sum() + gap * (widths.size - 1).coerceAtLeast(0)

internal fun columnBoundary(widths: List<Float>, index: Int, gap: Float, scroll: Int): Float =
    widths.take(index + 1).sum() + gap * index + gap / 2 - scroll
