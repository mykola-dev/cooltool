package ds.cooltool.metrics

/** Bounded in-memory history; enough slots for a 16K-wide chart at minimum stick width. */
const val MAX_CHART_HISTORY_SAMPLES = 8192

/** Sample-order geometry, not a stretched time axis. Missing samples still occupy a slot. */
data class HistoryBar(val slotsFromNewest: Int, val value: Double, val baseline: Double)

/** Percent uses range position (minimum = 0%, maximum = 100%), so it always fills upward. */
fun historyBars(history: List<ChartPoint>, range: PlotRange, percent: Boolean = false): List<HistoryBar> {
    val baseline = if (percent) 0.0 else range.fraction(0.0)
    return history.mapIndexedNotNull { index, point ->
        val value = point.value?.takeIf(Double::isFinite) ?: return@mapIndexedNotNull null
        HistoryBar(history.lastIndex - index, range.fraction(value), baseline)
    }
}

data class HistoryStick(val centerX: Float, val width: Float, val bar: HistoryBar)

/** Clip slots before normalization. Missing values must still consume their slot. */
fun visibleHistorySticks(
    history: List<ChartPoint>, range: PlotRange, widthPx: Float, preferredWidthPx: Float,
    percent: Boolean = false,
): List<HistoryStick> {
    if (!widthPx.isFinite() || widthPx < 1f || !preferredWidthPx.isFinite() || preferredWidthPx <= 0) return emptyList()
    val right = kotlin.math.floor(widthPx)
    val width = stickWidth(preferredWidthPx, right)
    val slots = kotlin.math.ceil(right.toDouble() / (width + 1)).toInt()
    val visible = history.subList((history.size - slots).coerceAtLeast(0), history.size)
    return historySticks(historyBars(visible, range, percent), widthPx, preferredWidthPx)
}

private fun stickWidth(preferred: Float, right: Float) = kotlin.math.floor(preferred + .5f).coerceIn(1f, right)

/** Fixed pixel-aligned width + exactly one physical pixel per adjacent sample slot.
 * Keep newest samples at the right edge and clip old slots, never narrow/stretch bars.
 */
fun historySticks(bars: List<HistoryBar>, widthPx: Float, preferredWidthPx: Float): List<HistoryStick> {
    if (!widthPx.isFinite() || widthPx < 1f || !preferredWidthPx.isFinite() || preferredWidthPx <= 0) return emptyList()
    val right = kotlin.math.floor(widthPx)
    val width = stickWidth(preferredWidthPx, right)
    return bars.mapNotNull { bar ->
        if (bar.slotsFromNewest < 0) return@mapNotNull null
        val x = right - width / 2 - bar.slotsFromNewest.toDouble() * (width + 1)
        // Keep a partially visible oldest stick; the chart canvas clips at the
        // gauge boundary instead of leaving up to one whole slot of empty space.
        if (x + width / 2 <= 0) null else HistoryStick(x.toFloat(), width, bar)
    }
}
