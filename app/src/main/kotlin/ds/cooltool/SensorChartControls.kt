package ds.cooltool

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.*
import ds.cooltool.cockpit.component.vernier.*
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.designsystem.ColorSettingRow
import ds.cooltool.metrics.*
import kotlin.math.roundToInt

internal val LocalChartPanelSpace = staticCompositionLocalOf<ds.cooltool.overlay.PanelSpace?> { null }

@Composable
internal fun ChartColorControl(draft: PanelAppearance, source: ChartSource, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val settings = draft.chartSettings(source)
    ColorSettingRow(stringResource(R.string.chart_color), settings.color,
        draft.chartArgb(ChartLane(source)), enabled, icon = CockpitIcon.Chart) {
        change(draft.withChartSettings(source, settings.copy(color = it)))
    }
}

/** A replacement is committed only by choosing an existing slot; dismissing changes nothing. */
@Composable
internal fun ChartReplacement(draft: PanelAppearance, source: ChartSource, enabled: Boolean,
    dismiss: () -> Unit, change: (PanelAppearance) -> Unit) {
    val words = ds.cooltool.panel.readingWords()
    CtDialog(onDismissRequest = dismiss, title = stringResource(R.string.chart_replace), actions = {
        CtButton(stringResource(R.string.action_cancel), dismiss, style = CtButtonStyle.Borderless)
    }) {
        draft.charts.forEachIndexed { index, lane ->
            CtButton(lane.metric?.let { words.title(it, draft.registry) } ?: stringResource(R.string.sensor_audio), {
                if (draft.chartSourceFree(source, index)) change(draft.withChartSource(index, source))
                dismiss()
            }, enabled = enabled)
        }
    }
}

@Composable
internal fun SensorChartControls(draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val source = metric.chartSource()
    val index = draft.charts.indexOfFirst { it.source == source }
    var replace by remember { mutableStateOf(false) }
    val canRemove = draft.charts.size > 1 || draft.visibleMetrics.isNotEmpty() || draft.gauges.isNotEmpty()
    val access = ds.cooltool.access.runtime.LocalAccess.current
    AppearanceToggle(stringResource(if (metric == PanelMetric.Audio) R.string.show_spectrum else R.string.show_chart), index >= 0,
        enabled && (index < 0 || canRemove)) { include ->
        if (!include) change(draft.withChartRemoved(index))
        else if (draft.charts.size == MaxChartLanes) replace = true
        else {
            change(draft.withChartAdded(source))
            access?.requestFor?.invoke(metric)
        }
    }
    ChartColorControl(draft, source, enabled, change)
    val setting = draft.chartSettings(source)
    if (metric == PanelMetric.Audio) {
        EqualizerIntervalVernier(draft.equalizerMillis, enabled) { change(draft.copy(equalizerMillis = it)) }
    } else {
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
    }
    val storedWidth = setting.barWidthDp ?: 0f
    var width by remember(storedWidth) { mutableFloatStateOf(storedWidth) }
    val global = stringResource(R.string.value_global_number)
    Vernier(width, { width = it }, stringResource(R.string.chart_bar_width), range = VernierRange(0f, 12f),
        step = .5f, default = 0f, enabled = enabled, icon = CockpitIcon.Width,
        formatter = { if (it == 0f) global.format("${draft.chartBarWidthDp}dp") else "${it}dp" },
        onValueChangeFinished = {
            if (width != storedWidth) change(draft.withChartSettings(source, setting.copy(barWidthDp = width.takeIf { it > 0f })))
        })
    if (metric == PanelMetric.Audio) EqualizerControls(draft, enabled, change, general = false)
    else LocalChartPanelSpace.current?.takeIf { it.panelWidthPx > 0 }?.let { geometry ->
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
    if (replace) ChartReplacement(draft, source, enabled, { replace = false }, change)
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
