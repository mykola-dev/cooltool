package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ds.cooltool.access.runtime.LocalAccess
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtComboField
import ds.cooltool.cockpit.component.CtDropdown
import ds.cooltool.cockpit.component.CtOption
import ds.cooltool.cockpit.effect.well
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import ds.cooltool.designsystem.*
import ds.cooltool.engine.SamplingEditState
import ds.cooltool.engine.SamplingEditor
import ds.cooltool.metrics.*
import ds.cooltool.panel.formatCpuRaw
import java.util.Locale
import kotlin.math.roundToInt

private fun SamplingEditState.editable(editor: SamplingEditor, interactionEnabled: Boolean) =
    interactionEnabled && (!saving || editor.liveSave) && !conflict

/** Directly under the access gate: the sensor's source choices (method, channel, CPU cores, volume, date/time format). */
@Composable
internal fun SensorSourceControls(
    state: SamplingEditState, editor: SamplingEditor, metric: PanelMetric,
    interactionEnabled: Boolean,
) {
    val draft = state.draft ?: return
    val enabled = state.editable(editor, interactionEnabled)
    val access = LocalAccess.current
    NetworkSourceControls(state, editor, metric, enabled)
    NotificationSourceControls(draft, editor, metric, enabled)
    if (metric == PanelMetric.CpuSystem) {
        MethodDropdown(draft.cpuMethod, CpuMethod.entries, enabled) { method ->
            editor.change(draft.copy(cpuMethod = method))
            access?.requestFor?.invoke(metric)
        }
    }
    if (metric in memoryMetrics) MethodDropdown(draft.memoryMethod, MemoryMethod.entries, enabled) {
        editor.change(draft.copy(memoryMethod = it))
    }
    if (metric in diskMetrics) {
        MethodDropdown(draft.diskMethod, DiskMethod.entries, enabled) {
            editor.change(draft.copy(diskMethod = it))
            access?.requestFor?.invoke(metric)
        }
    }
    if (metric == PanelMetric.CpuFrequency) {
        val resources = LocalContext.current.resources
        val choices = remember { cpuPolicyChoices(resources) }
        DeviceDropdown(stringResource(R.string.cpu_cores), draft.cpuPolicy, choices, enabled) { editor.change(draft.copy(cpuPolicy = it)) }
    }
    if (metric == PanelMetric.StorageAvailable) {
        val context = LocalContext.current
        val choices = remember { storageVolumeChoices(context) }
        DeviceDropdown(stringResource(R.string.storage_volume), draft.storageVolume, choices, enabled) { editor.change(draft.copy(storageVolume = it)) }
    }
    if (metric == PanelMetric.Clock) ClockPatternField(draft.clockPattern, enabled) { editor.change(draft.copy(clockPattern = it)) }
}

private val clockPresets = listOf("HH:mm", "HH:mm:ss", "h:mm a", "h:mm:ss a", "EEE HH:mm", "EEE dd.MM", "dd.MM.yyyy",
    "yyyy-MM-dd", "EEE, d MMM")

/** The date/time pattern: typed freely or replaced by a preset; only a valid pattern is saved. */
@Composable
private fun ClockPatternField(saved: String, enabled: Boolean, save: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(saved) }
    LaunchedEffect(saved) { if (ClockPatterns.isValid(text) && text != saved) text = saved }
    val now = remember { java.time.ZonedDateTime.now() }
    val presets = clockPresets.map { pattern ->
        CtOption(pattern, "$pattern · ${ClockPatterns.formatter(pattern)?.format(now).orEmpty()}")
    }
    CtComboField(text, { next ->
        text = next
        if (ClockPatterns.isValid(next) && next != saved) save(next)
    }, stringResource(R.string.clock_pattern), presets, enabled = enabled, mono = true,
        error = when {
            text.isEmpty() -> null
            !ClockPatterns.isValid(text) -> stringResource(R.string.clock_pattern_invalid)
            else -> null
        },
        onRestore = { text = DefaultClockPattern; if (saved != DefaultClockPattern) save(DefaultClockPattern) })
}

/** CPU usage text: the selected method's own unit or percent, in the shared units look. */
@Composable
internal fun CpuUnitsControls(state: SamplingEditState, editor: SamplingEditor, interactionEnabled: Boolean) {
    val draft = state.draft ?: return
    val unit = draft.cpuMethod.unit.takeIf { it != MetricUnit.Percent } ?: return
    UnitsSelector(listOf(true to nativeUnitLabel(unit), false to "%"), draft.cpuShowRaw,
        state.editable(editor, interactionEnabled)) { editor.change(draft.copy(cpuShowRaw = it)) }
}

/** The update interval; [SensorSourceDetails] shows what the source reads. */
@Composable
internal fun SensorMeasurementControls(
    state: SamplingEditState, editor: SamplingEditor, metric: PanelMetric, reading: State<MetricSample>,
    interactionEnabled: Boolean, registry: SensorRegistry, openGeneral: () -> Unit = {},
) {
    val draft = state.draft
    if (draft == null) {
        SamplingLoadState(state, editor)
        return
    }
    if (metric !in registry) return
    val enabled = state.editable(editor, interactionEnabled)
    SettingsSectionHeader(stringResource(R.string.measurement))
    if (registry[metric].runsPrograms) ProcessIntervalBox(openGeneral, enabled)
    else SensorIntervalControls(draft, metric, registry, enabled, editor::change)
    SamplingSaveStatus(state, editor)
}

/** The details page's last item: what the source reads, on demand. */
@Composable
internal fun SensorSourceDetails(state: SamplingEditState, metric: PanelMetric, reading: State<MetricSample>, registry: SensorRegistry) {
    val draft = state.draft ?: return
    if (metric !in registry) return
    var sourceExpanded by rememberSaveable(metric.storageKey) { mutableStateOf(false) }
    CtButton(stringResource(if (sourceExpanded) R.string.source_details_hide else R.string.source_details),
        { sourceExpanded = !sourceExpanded }, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
    if (sourceExpanded) LiveSourceDetails(metric, reading, draft, registry)
}

/** Reads the live sample in its own scope, so new samples leave the rest of the form alone. */
@Composable
private fun LiveSourceDetails(metric: PanelMetric, reading: State<MetricSample>, draft: SamplingSettings, registry: SensorRegistry) {
    SourceDetails(sourceDescription(metric, reading.value, draft, registry, ds.cooltool.panel.readingWords(), LocalContext.current.resources))
}

@Composable
private fun <T : MeasurementMethod> MethodDropdown(current: T, methods: List<T>, enabled: Boolean, select: (T) -> Unit) {
    val shellLink = stringResource(R.string.title_shell_link)
    CtDropdown(stringResource(R.string.chart_source_label), current, ds.cooltool.panel.readingWords().let { words ->
        methods.map { CtOption(it, words.method(it), badge = shellLink.takeIf { _ -> (it as? CpuMethod)?.shellLink == true }) }
    }, { if (it != current) select(it) }, enabled = enabled)
}

/** A stored id from [choices]; an id this device no longer lists stays selectable by its raw name. */
@Composable
private fun DeviceDropdown(label: String, current: String, choices: List<DeviceChoice>, enabled: Boolean, select: (String) -> Unit) {
    val options = (choices.takeIf { list -> list.any { it.id == current } } ?: choices + DeviceChoice(current, current))
        .map { CtOption(it.id, it.label) }
    CtDropdown(label, current, options, { if (it != current) select(it) }, enabled = enabled)
}

/** In place of the slider: a sensor that runs a program has no interval of its own. */
@Composable
private fun ProcessIntervalBox(openGeneral: () -> Unit, enabled: Boolean) {
    ds.cooltool.cockpit.component.CtStateBox(ds.cooltool.cockpit.icon.CockpitIcon.Time, stringResource(R.string.uses_process_interval)) {
        CtButton(stringResource(R.string.action_change), openGeneral, enabled = enabled, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
    }
}

/**
 * One wheel: detent 0 follows the global interval and is the default; the rest are the sensor's own.
 * For HTTP and Home Assistant that is the Network interval, and no stop is below their minimum.
 */
@Composable
private fun SensorIntervalControls(
    draft: SamplingSettings, metric: PanelMetric, registry: SensorRegistry,
    enabled: Boolean, change: (SamplingSettings) -> Unit,
) {
    val network = registry[metric].network
    val global = draft.selection(metric) == RefreshRate.Global
    val recommended = draft.copy(overrides = draft.overrides - metric).requestedMillis(metric, registry)
    IntervalVernier(stringResource(R.string.update_interval), if (global) null else draft.requestedMillis(metric, registry).coerceAtMost(registry[metric].maximumMillis), enabled,
        default = recommended, global = true, globalMillis = draft.globalMillis(metric, registry),
        minimum = if (network) registry[metric].minimumMillis else 0, maximum = registry[metric].maximumMillis,
        icon = ds.cooltool.cockpit.icon.CockpitIcon.Time) {
        change(draft.copy(overrides = if (it == null) draft.overrides - metric else draft.overrides + (metric to RefreshRate.Custom(it))))
    }
}

@Composable
internal fun GlobalSamplingControls(state: SamplingEditState, editor: SamplingEditor, enabled: Boolean) {
    val draft = state.draft ?: state.saved
    if (draft == null) {
        SamplingLoadState(state, editor)
        return
    }
    IntervalVernier(stringResource(R.string.update_interval), draft.globalMillis, enabled && state.draft != null && !state.conflict, default = 2_000,
        icon = ds.cooltool.cockpit.icon.CockpitIcon.Time) {
        editor.change(draft.copy(globalMillis = it))
    }
    IntervalVernier(stringResource(R.string.process_interval), draft.processMillis, enabled && state.draft != null && !state.conflict,
        default = DefaultProcessMillis, minimum = MinProcessMillis, icon = ds.cooltool.cockpit.icon.CockpitIcon.Time,
        help = stringResource(R.string.process_interval_help)) {
        editor.change(draft.copy(processMillis = it))
    }
    IntervalVernier(stringResource(R.string.network_interval), draft.networkMillis, enabled && state.draft != null && !state.conflict,
        default = DefaultNetworkMillis, minimum = MinNetworkMillis, maximum = MaxNetworkIntervalMillis,
        icon = ds.cooltool.cockpit.icon.CockpitIcon.Time) {
        editor.change(draft.copy(networkMillis = it))
    }
    SamplingSaveStatus(state, editor)
}

@Composable
private fun SamplingLoadState(state: SamplingEditState, editor: SamplingEditor) {
    if (state.error == null) ds.cooltool.cockpit.component.CtLoading()
    else ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.measurement_not_loaded), stringResource(R.string.action_retry), editor::load)
}

@Composable
private fun SamplingSaveStatus(state: SamplingEditState, editor: SamplingEditor) {
    state.error?.let {
        ds.cooltool.cockpit.component.CtErrorBox(stringResource(it.res), if (state.conflict) stringResource(R.string.reload_saved_settings) else stringResource(R.string.retry_save),
            if (state.conflict) editor::reloadSaved else editor::apply, actionEnabled = !state.saving)
    }
}

/** Interval as a Vernier over [intervalStops]; commits when the wheel settles. */
@Composable
internal fun IntervalVernier(
    title: String, millis: Long, enabled: Boolean, default: Long? = null,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null, minimum: Long = 0, maximum: Long = MaxIntervalMillis,
    help: String? = null, select: (Long) -> Unit,
) = IntervalVernier(title, millis, enabled, default, global = false, globalMillis = null, icon = icon,
    minimum = minimum, maximum = maximum, help = help) {
    it?.let(select)
}

/**
 * With [global], detent 0 is "Global" (a null value) and Reset returns to it; [default] then
 * only seeds the detents around the sensor's recommended cadence.
 */
@Composable
internal fun IntervalVernier(
    title: String, millis: Long?, enabled: Boolean, default: Long?, global: Boolean, globalMillis: Long?,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null, minimum: Long = 0, maximum: Long = MaxIntervalMillis,
    help: String? = null, select: (Long?) -> Unit,
) {
    val stops: List<Long?> = remember(millis, default, global, minimum, maximum) {
        (if (global) listOf(null) else emptyList()) +
            (intervalStops((millis ?: default ?: 1_000).coerceAtLeast(minimum), maximum) +
                listOfNotNull(default).flatMap { intervalStops(it, maximum) }).filter { it >= minimum }.distinct().sorted()
    }
    var index by remember(stops) {
        mutableStateOf(if (millis == null) 0 else stops.indexOf(millis.coerceIn(250, maximum)).coerceAtLeast(0))
    }
    val resetIndex = if (global) 0 else default?.let { stops.indexOf(it).takeIf { i -> i >= 0 } }
    val globalText = stringResource(R.string.value_global)
    val globalNumber = stringResource(R.string.value_global_number)
    ds.cooltool.cockpit.component.vernier.Vernier(
        index.toFloat(), { index = it.roundToInt().coerceIn(0, stops.lastIndex) }, title,
        range = ds.cooltool.cockpit.component.vernier.VernierRange(0f, stops.lastIndex.toFloat()),
        default = resetIndex?.toFloat(),
        formatter = { stops[it.roundToInt().coerceIn(0, stops.lastIndex)]?.let(::formatInterval)
            ?: globalMillis?.let { g -> globalNumber.format(formatInterval(g)) } ?: globalText },
        rangeLabel = stops.filterNotNull().let { "${formatInterval(it.first())} – ${formatInterval(it.last())}" },
        resetText = globalMillis?.takeIf { global }?.let(::formatInterval),
        enabled = enabled, pxPerStep = 24.dp, icon = icon, help = help,
        onValueChangeFinished = { if (stops[index] != millis) select(stops[index]) },
    )
}

/** Technical source notes in one recessed block; opening it scrolls the block smoothly into view. */
@Composable
private fun SourceDetails(lines: List<String>) {
    val c = ds.cooltool.cockpit.theme.Cockpit.colors
    val shape = ds.cooltool.cockpit.theme.Cockpit.shapes.regular
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // Room below the block too, so its end clears the gesture bar.
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, size.width.toFloat(), size.height + margin))
    }
    androidx.compose.foundation.layout.Column(
        androidx.compose.ui.Modifier.fillMaxWidth()
            .onSizeChanged { size = it }
            .bringIntoViewRequester(requester)
            .well(shape, ring = c.line).padding(12.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        lines.forEach { ds.cooltool.cockpit.text.CtText(it, ds.cooltool.cockpit.theme.Cockpit.type.data, color = c.fg2) }
    }
}
