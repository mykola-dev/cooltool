package ds.cooltool.metrics

/** Resizing preserves the actual left edge, except when the right screen edge requires a clamp. */
fun anchoredPanelLeft(previous: Int?, requested: Int, maximum: Int, reposition: Boolean): Int =
    (if (previous == null || reposition) requested else previous).coerceIn(0, maximum.coerceAtLeast(0))
