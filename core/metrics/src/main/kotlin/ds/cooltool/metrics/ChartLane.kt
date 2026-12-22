package ds.cooltool.metrics

/** What one chart lane draws: one sensor's history or the audio spectrum. */
sealed interface ChartSource {
    data class History(val metric: PanelMetric) : ChartSource {
        init { require(metric != PanelMetric.Audio) { "Audio uses the spectrum lane." } }
    }
    data object Equalizer : ChartSource
}

/**
 * One lane of the panel chart. Lanes sit side by side, left to right; each takes [weight] parts of
 * the chart width. It draws in its sensor's color at the chart opacity ([chartArgb]).
 */
data class ChartLane(
    val source: ChartSource,
    val weight: Int = DefaultChartWeight,
) {
    init {
        require(weight in ChartWeightRange)
    }

    val metric: PanelMetric? get() = (source as? ChartSource.History)?.metric
}

/** At most this many lanes share the chart. */
const val MaxChartLanes = 5
const val DefaultChartWeight = 100
val ChartWeightRange = 1..10_000
/** Space between neighbouring lanes, in [MinChartGapDp] half-dp steps. */
const val MaxChartGapDp = 32f
/** The global chart opacity of a new profile. */
const val DefaultChartOpacityPercent = 60

/** The sensor a lane belongs to; the spectrum is Audio's. */
val ChartLane.sensor: PanelMetric get() = metric ?: PanelMetric.Audio

/** Sensors drawn as history, in lane order. */
val PanelAppearance.historyMetrics: List<PanelMetric> get() = charts.mapNotNull { it.metric }

val PanelAppearance.hasEqualizer: Boolean get() = PanelMetric.Audio !in disabledMetrics && charts.any { it.source == ChartSource.Equalizer }

val PanelAppearance.hasAudio: Boolean get() = hasEqualizer ||
    (PanelMetric.Audio !in disabledMetrics && (PanelMetric.Audio in visibleMetrics || PanelMetric.Audio in gauges))

fun PanelMetric.chartSource(): ChartSource = if (this == PanelMetric.Audio) ChartSource.Equalizer else ChartSource.History(this)

val PanelAppearance.hasChart: Boolean get() = charts.isNotEmpty()

/** The source's own opacity, else the global chart opacity. */
fun PanelAppearance.chartOpacity(source: ChartSource): Int = chartSettings(source).opacityPercent ?: chartOpacityPercent

/**
 * A lane draws in its sensor's color (its own, else its plot color; the spectrum's default is
 * its own) at [chartOpacity]; the sensor color's alpha is not used.
 */
fun PanelAppearance.chartArgb(source: ChartSource): Long {
    val rgb = when (source) {
        ChartSource.Equalizer -> sensorColorOverride(PanelMetric.Audio, SensorColorChannel.Color) ?: DEFAULT_EQUALIZER_COLOR.toLong()
        is ChartSource.History -> sensorColorOverride(source.metric, SensorColorChannel.Color)
            ?: opaqueArgb(defaultGaugeColor(source.metric))
    } and 0xFFFFFFL
    return (kotlin.math.round(chartOpacity(source) * 255 / 100.0).toLong() shl 24) or rgb
}

/**
 * Replaces the lanes. A sensor that gains a lane is switched on; one that loses its last panel
 * use is switched off, like labels and gauges.
 */
fun PanelAppearance.withCharts(lanes: List<ChartLane>): PanelAppearance {
    val before = charts.map { it.metric ?: PanelMetric.Audio }.toSet()
    val after = lanes.map { it.metric ?: PanelMetric.Audio }.toSet()
    var next = copy(charts = lanes, disabledMetrics = disabledMetrics - (after - before))
    (before - after).forEach { next = next.withUnusedSensorDisabled(it) }
    return next
}

/** Replace a slot, keeping its weight/place and using the incoming source's remembered settings. */
fun PanelAppearance.withChartSource(index: Int, source: ChartSource): PanelAppearance {
    require(chartSourceFree(source, index))
    return withCharts(charts.toMutableList().also {
        it[index] = ChartLane(source, it[index].weight)
    })
}

/** A new lane at the right, as wide as an average lane. */
fun PanelAppearance.withChartAdded(source: ChartSource): PanelAppearance {
    require(charts.size < MaxChartLanes)
    val weight = if (charts.isEmpty()) DefaultChartWeight else
        (charts.sumOf { it.weight } / charts.size).coerceIn(ChartWeightRange)
    require(chartSourceFree(source, null))
    return withCharts(charts + ChartLane(source, weight))
}

/** Profile-local choices survive removing a lane. Null means follow the current global value. */
data class ChartSettings(val opacityPercent: Int? = null, val intervalMillis: Long? = null, val barWidthDp: Float? = null) {
    init {
        require(opacityPercent == null || opacityPercent in 0..100)
        require(intervalMillis == null || intervalMillis in 250..MaxIntervalMillis)
        require(barWidthDp == null || barWidthDp.isHalfStep(MinChartBarWidthDp, 12f))
    }
}

fun PanelAppearance.chartSettings(source: ChartSource): ChartSettings = chartSettings[source] ?: ChartSettings()

fun PanelAppearance.chartInterval(metric: PanelMetric): Long =
    if (metric == PanelMetric.Audio) equalizerMillis.toLong() else chartSettings(metric.chartSource()).intervalMillis ?: chartMillis

fun PanelAppearance.chartBarWidth(source: ChartSource): Float = chartSettings(source).barWidthDp ?: chartBarWidthDp

fun PanelAppearance.withChartSettings(source: ChartSource, settings: ChartSettings): PanelAppearance = copy(
    chartSettings = if (settings == ChartSettings()) chartSettings - source else chartSettings + (source to settings),
)

fun PanelAppearance.withChartRemoved(index: Int): PanelAppearance =
    withCharts(charts.toMutableList().also { it.removeAt(index) })

/** Moves lane [from] to [to]; the other lanes keep their order. */
fun PanelAppearance.withChartMoved(from: Int, to: Int): PanelAppearance =
    copy(charts = charts.toMutableList().also { it.add(to, it.removeAt(from)) })

/** Every lane equally wide. */
fun PanelAppearance.withEqualChartWeights(): PanelAppearance =
    copy(charts = charts.map { it.copy(weight = DefaultChartWeight) })

val PanelAppearance.chartWeightsEqual: Boolean get() = charts.map { it.weight }.distinct().size <= 1

/** Plottable sensors in the Sensors list [order]; Audio uses the spectrum instead of a history. */
fun PanelAppearance.chartSources(order: List<String> = emptyList()): List<ChartSource> =
    listedSensors.arrangedBy(order).filter { supportsPlot(it, registry) }.map { it.chartSource() }

/** Whether lane [index] (null: a new lane) may switch to [source]; every source appears once. */
fun PanelAppearance.chartSourceFree(source: ChartSource, index: Int?): Boolean =
    charts.withIndex().none { (i, lane) -> i != index && lane.source == source }
