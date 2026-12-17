package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtCheckboxRow
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.designsystem.AddSectionAction
import ds.cooltool.designsystem.ColorSettingRow
import androidx.compose.ui.unit.dp
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.LocalAccess
import ds.cooltool.access.runtime.AccessGate
import ds.cooltool.access.runtime.AccessBanner
import ds.cooltool.cockpit.component.CtStateTone
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.component.CtErrorBox
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.designsystem.SettingsSectionDivider
import ds.cooltool.designsystem.SettingsSectionHeader
import ds.cooltool.metrics.*
import ds.cooltool.overlay.playbackFftSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal val LocalEqualizerFrames = staticCompositionLocalOf<StateFlow<EqualizerFrame>> { MutableStateFlow(EqualizerFrame()) }

private fun EqualizerFrame.captureError() = takeIf { state == EqualizerState.Unavailable }
internal val LocalEqualizerAccess = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalPlaybackProjection = staticCompositionLocalOf { false }
internal val LocalPlaybackProjectionRequest = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalPlaybackProjectionError = staticCompositionLocalOf<String?> { null }
internal val LocalEqualizerRequestPending = staticCompositionLocalOf { false }

@Composable
internal fun PanelChartControls(
    draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.coerceIn(0, (draft.charts.size - 1).coerceAtLeast(0))
    var choosing by rememberSaveable { mutableStateOf(false) }
    val access = LocalAccess.current
    // The panel never ends up empty: the last lane stays while there are no labels or gauges.
    val othersShown = draft.visibleMetrics.isNotEmpty() || draft.gauges.isNotEmpty()
    val canRemove = draft.charts.size > 1 || othersShown
    // Placing a sensor on the panel asks for what it needs, like switching it on.
    fun requestFor(source: ChartSource) { (source as? ChartSource.History)?.let { access?.requestFor?.invoke(it.metric) } }
    val chooseCharts = stringResource(R.string.choose_charts)
    ChartLaneCards(draft, index, enabled, canRemove, select = { selected = it }, change = change) { slots ->
        SettingsSectionHeader(stringResource(R.string.charts), count = draft.charts.size) {
            // One fixed slot: the add action becomes the trash while a lane is held.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (slots.dragging) slots.trash()
                else AddSectionAction(chooseCharts, enabled) { choosing = true }
            }
        }
    }
    val lane = draft.charts.getOrNull(index)
    if (lane != null) {
        // The selected lane's settings follow its cards directly.
        ColorSettingRow(stringResource(R.string.chart_color), lane.color, draft.chartArgb(lane.copy(color = null)), enabled,
            icon = CockpitIcon.Chart) { color ->
            change(draft.copy(charts = draft.charts.toMutableList().also { it[index] = it[index].copy(color = color) }))
        }
        // The equalizer's settings belong to its lane; history lanes share the redraw below.
        if (lane.source == ChartSource.Equalizer) {
            EqualizerControls(draft, enabled, change)
            EqualizerIntervalVernier(draft.equalizerMillis, enabled) { change(draft.copy(equalizerMillis = it)) }
        }
    }
    if (draft.historyMetrics.isNotEmpty()) {
        SettingsSectionDivider()
        SettingsSectionHeader(stringResource(R.string.chart_redraw))
        IntervalVernier(stringResource(R.string.chart_update_interval), draft.chartMillis, enabled, default = AppearanceDefaults.chartMillis,
            icon = CockpitIcon.Time) {
            change(draft.copy(chartMillis = it))
        }
    }
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.chart_layout))
    SettingVernier(stringResource(R.string.chart_gap), draft.chartGapDp, 0..MaxChartGapDp.toInt(), enabled,
        default = AppearanceDefaults.chartGapDp, live = true, icon = CockpitIcon.Spacing, minimum = 0f) {
        change(draft.copy(chartGapDp = it))
    }
    SettingVernier(stringResource(R.string.chart_bar_width), draft.chartBarWidthDp, 1..12, enabled,
        default = AppearanceDefaults.chartBarWidthDp, live = true, icon = CockpitIcon.Width, minimum = MinChartBarWidthDp) { change(draft.copy(chartBarWidthDp = it)) }
    if (choosing) ChartChooser(draft, enabled, othersShown, dismiss = { choosing = false }, change = change,
        added = { source -> requestFor(source); selected = draft.charts.size })
}

/** Checklist of every chart source, like the label and gauge choosers: checked sources have a lane. */
@Composable
private fun ChartChooser(
    draft: PanelAppearance, enabled: Boolean, othersShown: Boolean,
    dismiss: () -> Unit, change: (PanelAppearance) -> Unit, added: (ChartSource) -> Unit,
) {
    // Clear all turns into Undo until the chooser closes or another box is toggled.
    var beforeClear by remember { mutableStateOf<PanelAppearance?>(null) }
    val words = ds.cooltool.panel.readingWords()
    val equalizer = stringResource(R.string.chart_equalizer)
    CtDialog(onDismissRequest = dismiss, title = stringResource(R.string.charts),
        actions = {
            val undo = beforeClear
            if (undo != null) CtButton(stringResource(R.string.action_undo), { beforeClear = null; change(undo) },
                style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill, enabled = enabled)
            else CtButton(stringResource(R.string.action_clear_all), {
                beforeClear = draft
                change(draft.withCharts(emptyList()))
            }, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill,
                enabled = enabled && draft.charts.isNotEmpty() && othersShown)
            Spacer(Modifier.weight(1f))
            CtButton(stringResource(R.string.action_done), dismiss, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
        },
    ) {
        val sources = remember(draft.registry) { draft.chartSources() }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            items(sources, key = { (it as? ChartSource.History)?.metric?.storageKey ?: "equalizer" }) { source ->
                val at = draft.charts.indexOfFirst { it.source == source }
                val checked = at >= 0
                val title = (source as? ChartSource.History)?.let { words.title(it.metric, draft.registry) } ?: equalizer
                CtCheckboxRow(title, checked, { include ->
                    beforeClear = null
                    if (include && !checked && draft.charts.size < MaxChartLanes) {
                        change(draft.withChartAdded(source)); added(source)
                    } else if (!include && checked) change(draft.withChartRemoved(at))
                }, enabled = enabled && if (checked) draft.charts.size > 1 || othersShown else draft.charts.size < MaxChartLanes)
            }
        }
    }
}

/**
 * Both sources share the same sections. Playback shows its native fixed FFT size;
 * microphone allows the configured sizes. Both require Android audio access.
 */
@Composable
private fun EqualizerControls(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    SettingsSectionHeader(stringResource(R.string.audio_source))
    CtSegmented(listOf(EqualizerSource.Microphone, EqualizerSource.Playback, EqualizerSource.PlaybackAlt)
        .map { CtSegment(it, it.label()) }, draft.equalizerSource,
        onSelect = { change(draft.copy(equalizerSource = it)) },
        contentDescription = stringResource(R.string.audio_source), enabled = enabled, fill = true)
    val request = LocalEqualizerAccess.current
    val requestEnabled = enabled && !LocalEqualizerRequestPending.current
    val alt = draft.equalizerSource == EqualizerSource.PlaybackAlt
    val unsupported = alt && android.os.Build.VERSION.SDK_INT < 29
    val access = LocalAccess.current
    val audioAllowed = access?.state(Access.Microphone)?.granted == true
    val sourceExplanation = stringResource(when (draft.equalizerSource) {
        EqualizerSource.Microphone -> R.string.audio_mic_explanation
        EqualizerSource.Playback -> R.string.audio_playback_explanation
        EqualizerSource.PlaybackAlt -> R.string.audio_playback_alt_explanation
    })
    if (!unsupported) AccessGate(setOf(Access.Microphone, Access.Overlay), enabled = requestEnabled,
        onRequest = { if (it == Access.Microphone) request() else access?.request?.invoke(it) },
        explanation = { permission ->
            if (permission != Access.Microphone) null else sourceExplanation
        })
    AccessBanner(unsupported, CockpitIcon.Speaker, stringResource(R.string.playback_alt_unavailable), stringResource(R.string.requires_android_10),
        null, tone = CtStateTone.Down)
    AccessBanner(alt && !unsupported && !LocalPlaybackProjection.current,
        CockpitIcon.Speaker, stringResource(R.string.needs_screen_sharing),
        LocalPlaybackProjectionError.current ?: stringResource(R.string.screen_sharing_explanation),
        stringResource(R.string.action_allow), LocalPlaybackProjectionRequest.current, requestEnabled)
    if (audioAllowed && !unsupported) {
        // Only the chart settings need capture errors. Healthy FFT frames leave the form alone.
        val frames = LocalEqualizerFrames.current
        val errors = remember(frames) { frames.map { it.captureError() } }
        val initial = remember(frames) { frames.value.captureError() }
        val frame = errors.collectAsStateWithLifecycle(initial).value
        if (frame != null && frame.source == draft.equalizerSource) {
            CtErrorBox(frame.problem?.text() ?: stringResource(R.string.audio_unavailable), stringResource(R.string.action_retry), request)
        }
    }
    val pcm = draft.equalizerSource != EqualizerSource.Playback
    val playbackSize = remember { playbackFftSize() }
    val fftSizes = if (pcm) EqualizerFftSizes else listOfNotNull(playbackSize)
    SettingsSectionHeader(stringResource(R.string.fft_size))
    CtSegmented(if (fftSizes.isEmpty()) listOf(CtSegment(0, stringResource(R.string.value_unavailable))) else
        fftSizes.map { CtSegment(it, if (it % 1024 == 0) "${it / 1024}K" else "$it") },
        if (alt) draft.equalizerPlaybackFftSize else if (pcm) draft.equalizerFftSize else playbackSize ?: 0,
        onSelect = { change(if (alt) draft.copy(equalizerPlaybackFftSize = it) else draft.copy(equalizerFftSize = it)) },
        contentDescription = stringResource(R.string.fft_size), enabled = enabled && pcm && !unsupported, fill = true)
    SettingVernier(stringResource(R.string.eq_decay), draft.equalizerDecayMillis, 0..MaxSpectrumDecayMillis, enabled,
        default = DefaultSpectrumDecayMillis, unit = "ms", step = 50, icon = CockpitIcon.Time) { change(draft.copy(equalizerDecayMillis = it)) }
    EqualizerValueVernier(stringResource(R.string.eq_slope), draft.equalizerSlopeTenthsDb, (0..45).toList(),
        EqualizerSlopeTenthsDb, enabled, CockpitIcon.Chart, {
            "${java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(it / 10.0)} dB/oct"
        }) { change(draft.copy(equalizerSlopeTenthsDb = it)) }
    EqualizerValueVernier(stringResource(R.string.eq_minimum_frequency), draft.equalizerMinimumHz,
        (EqualizerFrequencyStops + draft.equalizerMinimumHz).distinct().sorted().filter { it < draft.equalizerMaximumHz },
        EqualizerLowHz, enabled, CockpitIcon.Frequency, { "$it Hz" }) { change(draft.copy(equalizerMinimumHz = it)) }
    EqualizerValueVernier(stringResource(R.string.eq_maximum_frequency), draft.equalizerMaximumHz,
        (EqualizerFrequencyStops + draft.equalizerMaximumHz).distinct().sorted().filter { it > draft.equalizerMinimumHz },
        EqualizerHighHz, enabled, CockpitIcon.Frequency, { "$it Hz" }) { change(draft.copy(equalizerMaximumHz = it)) }
}

@Composable
private fun EqualizerIntervalVernier(millis: Int, enabled: Boolean, select: (Int) -> Unit) {
    EqualizerValueVernier(stringResource(R.string.chart_update_interval), millis, EqualizerIntervals,
        EQUALIZER_INTERVAL_MILLIS.toInt(), enabled, CockpitIcon.Time, { "$it ms" }, select)
}

@Composable
private fun EqualizerValueVernier(
    title: String, value: Int, stops: List<Int>, default: Int, enabled: Boolean,
    icon: CockpitIcon, label: (Int) -> String, select: (Int) -> Unit,
) {
    var index by androidx.compose.runtime.remember(value, stops) {
        androidx.compose.runtime.mutableIntStateOf(stops.indexOf(value).coerceAtLeast(0))
    }
    ds.cooltool.cockpit.component.vernier.Vernier(
        index.toFloat(), { index = kotlin.math.round(it).toInt().coerceIn(0, stops.lastIndex) }, title,
        range = ds.cooltool.cockpit.component.vernier.VernierRange(0f, stops.lastIndex.toFloat()),
        default = stops.indexOf(default).takeIf { it >= 0 }?.toFloat(),
        formatter = { label(stops[kotlin.math.round(it).toInt().coerceIn(0, stops.lastIndex)]) },
        rangeLabel = "${label(stops.first())} – ${label(stops.last())}",
        enabled = enabled, pxPerStep = 20.dp, icon = icon,
        onValueChangeFinished = { if (stops[index] != value) select(stops[index]) },
    )
}
