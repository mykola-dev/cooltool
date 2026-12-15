package ds.cooltool.panel

/** Decelerating center scale: monotonic and contained by the window surface. */
fun panelEntranceScale(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    val remaining = 1f - t
    return 1f - remaining * remaining
}
