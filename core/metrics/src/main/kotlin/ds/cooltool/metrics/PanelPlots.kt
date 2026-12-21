package ds.cooltool.metrics


data class PlotRange(val minimum: Double, val maximum: Double) {
    init { require(minimum.isFinite() && maximum.isFinite() && minimum < maximum && (maximum - minimum).isFinite()) }
    fun fraction(value: Double): Double = ((value - minimum) / (maximum - minimum)).coerceIn(0.0, 1.0)
}

/**
 * Gauges fill upward; magnitude mode uses the readable bound on the value's side. A [logarithmic]
 * gauge with a positive range fills by the value's logarithm (silence is empty).
 */
fun gaugeFillFraction(value: Double, range: PlotRange, magnitude: Boolean, logarithmic: Boolean = false): Double? {
    if (!value.isFinite()) return null
    if (logarithmic && range.minimum > 0) return if (value <= range.minimum) 0.0
        else (kotlin.math.ln(value / range.minimum) / kotlin.math.ln(range.maximum / range.minimum)).coerceIn(0.0, 1.0)
    if (!magnitude) return range.fraction(value)
    val reference = if (value < 0) -range.minimum else range.maximum
    if (reference <= 0) return null
    return (kotlin.math.abs(value) / reference).coerceIn(0.0, 1.0)
}

fun supportsPlot(metric: PanelMetric) = MetricCatalog[metric].unit !in setOf(MetricUnit.Clock, MetricUnit.Text)
fun supportsPlot(metric: PanelMetric, registry: SensorRegistry) =
    registry[metric].unit !in setOf(MetricUnit.Clock, MetricUnit.Text)

/** GNSS plots count used-in-fix satellites, never a fabricated percentage. */
fun MetricSample.plotValue(): Double? = if (!state.hasReading) null else when (val data = value) {
    is MetricValue.Number -> data.value.takeIf(Double::isFinite)
    is MetricValue.Satellites -> data.used.toDouble()
    else -> null
}

/** Only a ready (or late, Stale) two-state reading has a state; no numeric/string truthiness. */
fun MetricSample.binaryValue(): Boolean? =
    (value as? MetricValue.Label)?.positive?.takeIf { state.hasReading }

fun customPlotRange(metric: PanelMetric, appearance: PanelAppearance, cpuMethod: CpuMethod): PlotRange? =
    if (metric == PanelMetric.CpuSystem) null
    else appearance.ranges[metric]

fun PanelAppearance.withPlotRange(metric: PanelMetric, cpuMethod: CpuMethod, range: PlotRange?): PanelAppearance =
    if (metric == PanelMetric.CpuSystem) this
    else copy(ranges = if (range == null) ranges - metric else ranges + (metric to range))

fun plotRange(
    metric: PanelMetric, readings: Map<PanelMetric, MetricSample>, appearance: PanelAppearance,
    cpuMethod: CpuMethod = readings[PanelMetric.CpuSystem]?.cpuMethod ?: CpuMethod.KernelTime,
): PlotRange? {
    if (metric == PanelMetric.CpuSystem) return PlotRange(0.0, 100.0)
    appearance.ranges[metric]?.let { return it }
    // A capacity sensor without a measured total has no range: never an invented one.
    return autoPlotRange(metric, readings)
}

/** The range without the user's custom bounds: measured references where known, else the suggested scale. */
fun autoPlotRange(metric: PanelMetric, readings: Map<PanelMetric, MetricSample>): PlotRange? {
    fun capacity(total: PanelMetric) = readings[total]?.plotValue()?.takeIf { it > 0 }?.let { PlotRange(0.0, it) }
    return when (metric) {
        PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> capacity(PanelMetric.MemoryTotal)
        PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> capacity(PanelMetric.StorageTotal)
        // The selected policy's readable cpuinfo_max_freq, else the suggested scale.
        PanelMetric.CpuFrequency -> readings[metric]?.cpuReference?.takeIf { it > 0 }?.let { PlotRange(0.0, it) }
            ?: scalePolicy(metric)?.suggested
        else -> scalePolicy(metric)?.suggested
    }
}

/** The range Percent text divides by; null when no bound is known (never a made-up percentage). */
fun PanelAppearance.percentRange(metric: PanelMetric, sample: MetricSample): PlotRange? =
    sample.capacity?.takeIf { it > 0 }?.let { PlotRange(0.0, it) }
        ?: plotRange(metric, mapOf(metric to sample), this).takeIf { capacityMetric(metric) == null }

/** Column-major order, stable cells unlike variable-width left-to-right flow. */
fun <T> tableColumns(items: List<T>, count: Int): List<List<T>> {
    require(count in 1..4)
    if (items.isEmpty()) return emptyList()
    val rows = (items.size + count - 1) / count
    return (0 until count).map { column -> items.drop(column * rows).take(rows) }
}

/** Reduce the requested maximum rather than splitting a number/unit between columns. */
fun fittingColumns(requested: Int, availableWidth: Double, itemWidth: Double, gap: Double): Int {
    require(requested in 1..4)
    if (!availableWidth.isFinite() || !itemWidth.isFinite() || itemWidth <= 0 || gap < 0) return 1
    return ((availableWidth + gap) / (itemWidth + gap)).toInt().coerceIn(1, requested)
}

data class ChartPoint(val atMillis: Long, val value: Double?)

/** Whole pixel cells only: wrapping must not reserve an unused fractional column. */
fun gaugeStripWidthPx(panelWidthPx: Float, cellWidthPx: Int, count: Int): Int {
    require(panelWidthPx.isFinite() && panelWidthPx > 0 && cellWidthPx > 0 && count >= 0)
    if (count == 0) return 0
    val columns = (panelWidthPx * .45f / cellWidthPx).toInt().coerceAtLeast(1).coerceAtMost(count)
    return columns * cellWidthPx
}
