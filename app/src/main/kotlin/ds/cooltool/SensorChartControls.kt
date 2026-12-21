package ds.cooltool

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.*
import ds.cooltool.cockpit.component.vernier.*
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.metrics.*
import kotlin.math.roundToInt

internal val LocalChartPanelSpace = staticCompositionLocalOf<ds.cooltool.overlay.PanelSpace?> { null }

/** This source's chart opacity; detent 0 follows the global one. Layout and the sensor edit the same value. */
@Composable
internal fun ChartOpacityControl(draft: PanelAppearance, source: ChartSource, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val setting = draft.chartSettings(source)
    val stored = setting.opacityPercent?.toFloat() ?: 0f
    var value by remember(stored) { mutableFloatStateOf(stored) }
    val global = stringResource(R.string.value_global_number)
    Vernier(value, { value = it }, stringResource(R.string.chart_opacity), range = VernierRange(0f, 100f),
        step = 5f, default = 0f, enabled = enabled, icon = CockpitIcon.Opacity,
        formatter = { if (it == 0f) global.format("${draft.chartOpacityPercent}%") else "${it.roundToInt()}%" },
        onValueChangeFinished = {
            if (value != stored) change(draft.withChartSettings(source,
                setting.copy(opacityPercent = value.roundToInt().takeIf { it > 0 })))
        })
}

private enum class Placement { Label, Gauge, Chart }

/**
 * Where the sensor shows on the panel: Label, Gauge and Chart toggle independently. Chart is
 * disabled when all lanes are taken, or while it is the panel's only content.
 */
@Composable
internal fun SensorPlacement(
    draft: PanelAppearance, metric: PanelMetric, plot: Boolean, enabled: Boolean,
    change: (next: PanelAppearance, included: Boolean) -> Unit,
) {
    val source = metric.chartSource()
    val index = draft.charts.indexOfFirst { it.source == source }
    val canRemove = draft.charts.size > 1 || draft.visibleMetrics.isNotEmpty() || draft.gauges.isNotEmpty()
    val full = index < 0 && draft.charts.size >= MaxChartLanes
    val access = ds.cooltool.access.runtime.LocalAccess.current
    val options = listOfNotNull(
        CtSegment(Placement.Label, stringResource(R.string.place_label), CockpitIcon.Label),
        CtSegment(Placement.Gauge, stringResource(R.string.gauge), CockpitIcon.Gauge).takeIf { plot },
        CtSegment(Placement.Chart, stringResource(R.string.page_chart), CockpitIcon.Chart).takeIf { plot },
    )
    val shown = setOfNotNull(
        Placement.Label.takeIf { metric in draft.visibleMetrics },
        Placement.Gauge.takeIf { metric in draft.gauges },
        Placement.Chart.takeIf { index >= 0 },
    )
    val title = stringResource(R.string.show_on_panel)
    CtSubheader(title)
    CtMultiSegmented(options, shown, { place, include ->
        when (place) {
            Placement.Label -> change(draft.withVisibility(metric, include), include)
            Placement.Gauge -> change(draft.withGauge(metric, include), include)
            Placement.Chart -> if (!include) change(draft.withChartRemoved(index), false) else {
                change(draft.withChartAdded(source), false)
                access?.requestFor?.invoke(metric)
            }
        }
    }, title, enabled = enabled,
        disabled = setOfNotNull(Placement.Chart.takeIf { full || (index >= 0 && !canRemove) }),
        help = if (full) stringResource(R.string.chart_lanes_full) else null)
}

/** This source's chart opacity and bar width. */
@Composable
internal fun SensorChartLook(draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val source = metric.chartSource()
    ChartOpacityControl(draft, source, enabled, change)
    val setting = draft.chartSettings(source)
    val storedWidth = setting.barWidthDp ?: 0f
    var width by remember(storedWidth) { mutableFloatStateOf(storedWidth) }
    val global = stringResource(R.string.value_global_number)
    Vernier(width, { width = it }, stringResource(R.string.chart_bar_width), range = VernierRange(0f, 12f),
        step = .5f, default = 0f, enabled = enabled, icon = CockpitIcon.Width,
        formatter = { if (it == 0f) global.format("${draft.chartBarWidthDp}dp") else "${it}dp" },
        onValueChangeFinished = {
            if (width != storedWidth) change(draft.withChartSettings(source, setting.copy(barWidthDp = width.takeIf { it > 0f })))
        })
}

/** History interval with its visible duration, or the spectrum's capture settings. */
@Composable
internal fun SensorChartTiming(draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val source = metric.chartSource()
    val index = draft.charts.indexOfFirst { it.source == source }
    val setting = draft.chartSettings(source)
    if (metric == PanelMetric.Audio) {
        EqualizerIntervalVernier(draft.equalizerMillis, enabled) { change(draft.copy(equalizerMillis = it)) }
        EqualizerControls(draft, enabled, change, general = false)
        return
    }
    val stops = (listOf(250L, 500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 60_000L) +
        listOfNotNull(setting.intervalMillis)).distinct().sorted()
    val stored = setting.intervalMillis?.let { stops.indexOf(it) + 1 } ?: 0
    var value by remember(stored, stops) { mutableIntStateOf(stored) }
    val global = stringResource(R.string.value_global_number)
    fun label(millis: Long) = if (millis < 1000) "$millis ms" else "${millis / 1000.0} s"
    Vernier(value.toFloat(), { value = it.roundToInt().coerceIn(0, stops.size) }, stringResource(R.string.chart_update_interval),
        range = VernierRange(0f, stops.size.toFloat()), default = 0f, enabled = enabled, pxPerStep = 20.dp,
        formatter = { v -> v.roundToInt().let { if (it == 0) global.format(label(draft.chartMillis)) else label(stops[it - 1]) } },
        icon = CockpitIcon.Time, onValueChangeFinished = {
            if (value != stored) change(draft.withChartSettings(source, setting.copy(intervalMillis = stops.getOrNull(value - 1))))
        })
    LocalChartPanelSpace.current?.takeIf { it.panelWidthPx > 0 }?.let { geometry ->
        val lane = draft.charts.getOrNull(index)
        if (lane != null) {
            val available = geometry.panelWidthPx - draft.chartGapDp * geometry.density * (draft.charts.size - 1)
            val laneWidth = available * lane.weight / draft.charts.sumOf { it.weight }
            val step = maxOf(1.0, draft.chartBarWidth(source) * geometry.density) + 1.0
            if (laneWidth > 0) {
                val slots = kotlin.math.ceil(laneWidth / step).toLong().coerceAtMost(MAX_CHART_HISTORY_SAMPLES.toLong())
                ds.cooltool.cockpit.text.CtText(stringResource(R.string.chart_visible_duration,
                    java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
                        .format(slots * draft.chartInterval(metric) / 1000.0)),
                    ds.cooltool.cockpit.theme.Cockpit.type.secondary)
            }
        }
    }
}

@Composable
internal fun AudioLevelControls(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    CtSegmented(AudioLevelMode.entries.map { CtSegment(it, stringResource(
        if (it == AudioLevelMode.RMS) R.string.audio_level_rms else R.string.audio_level_peak)) }, draft.audioLevelMode,
        { change(draft.copy(audioLevelMode = it)) }, stringResource(R.string.audio_level), enabled = enabled, fill = true)
    SettingVernier(stringResource(R.string.eq_decay), draft.audioLevelDecayMillis, 0..MaxSpectrumDecayMillis, enabled,
        default = DefaultSpectrumDecayMillis, unit = "ms", step = 50, icon = CockpitIcon.Time) {
        change(draft.copy(audioLevelDecayMillis = it))
    }
}
