package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtIconDropdown
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.designsystem.*
import ds.cooltool.engine.*
import ds.cooltool.metrics.*
import ds.cooltool.panel.SensorIconChoices
import ds.cooltool.metrics.shortLabel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ds.cooltool.panel.panelIcon
import ds.cooltool.panel.sensorIcon
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Already scoped to one stable ID; never a second sensor dropdown. */
@Composable
internal fun SensorAppearanceControls(
    metric: PanelMetric, state: AppearanceEditState, editor: AppearanceEditor,
    inputs: SensorControlInputs, enabled: Boolean,
    initialPage: SensorDetailPage = SensorDetailPage.Sensor,
    status: @Composable () -> Unit = {},
    /** Permission requests and source choices, directly under the switch. */
    source: @Composable () -> Unit = {},
    /** Extra units choice for the text label (the CPU method's raw/percent text). */
    textUnits: @Composable () -> Unit = {},
    /** Interval and source details, the first section of Advanced. */
    measurement: @Composable () -> Unit = {},
    /** What the source reads, the last item of Advanced. */
    sourceDetails: (@Composable () -> Unit)? = null,
    /** A custom sensor's source editor, the last section of Sensor. */
    customSource: @Composable () -> Unit = {},
    /** The first field of Appearance (a custom sensor's Name). */
    name: @Composable () -> Unit = {},
    onEnabledChange: (Boolean) -> Unit = {},
) {
    val draft = state.draft ?: return
    if (metric !in draft.registry) return
    val editable = enabled && state.error != AppearanceError.Conflict && (!state.saving || editor.liveSave)
    val on = metric !in draft.disabledMetrics
    val plot = supportsPlot(metric, draft.registry)
    val pages = SensorDetailPage.entries
    val pager = key(metric) { rememberPagerState(pages.indexOf(initialPage)) { pages.size } }
    val scope = rememberCoroutineScope()
    // Hidden tabs stay composed, so leaving one ends its text edit (and saves it) by dropping focus.
    val focusManager = LocalFocusManager.current
    if (!ds.cooltool.cockpit.theme.isTelevision) LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { focusManager.clearFocus() }
    }
    Column(Modifier.fillMaxSize()) {
    ds.cooltool.cockpit.component.CtTabs(pages.map { stringResource(it.title) }, pager.currentPage,
        onSelect = { scope.launch { pager.animateScrollToPage(it) } },
        modifier = Modifier.cockpitTabBar(), enabled = editable,
        inkPosition = { pager.currentPage + pager.currentPageOffsetFraction })
    HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = preloadedPages(pager),
        userScrollEnabled = editable) { index ->
    val page = pages[index]
    val scroll = rememberScrollState()
    CompositionLocalProvider(ds.cooltool.custom.LocalSettingsScroll provides scroll,
        ds.cooltool.custom.LocalSettingsPageShown provides (pager.currentPage == index)) {
    ds.cooltool.cockpit.component.CtSettingsColumn(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = LocalBottomBarInset.current),
        spacing = 12.dp, obscuredBottom = LocalBottomBarInset.current,
    ) {
    status()
    if (page == SensorDetailPage.Sensor) {
    AppearanceToggle(stringResource(R.string.sensor_enabled), on, editable) {
        editor.change(draft.withSensorEnabled(metric, it))
        onEnabledChange(it)
    }
    SensorPlacement(draft, metric, plot, editable, editor::change)
    SettingsSectionDivider()
    source()
    if (hasAmountChoice(metric)) {
        val labels = if (metric == PanelMetric.CpuHeadroom) stringResource(R.string.amount_usage) to stringResource(R.string.amount_headroom)
            else stringResource(R.string.amount_used) to stringResource(R.string.amount_available)
        CtSegmented(listOf(CtSegment(AmountShown.Used, labels.first), CtSegment(AmountShown.Free, labels.second)),
            draft.amountShown(metric), { amount ->
                editor.change(draft.copy(amounts = if (amount == AmountShown.Free) draft.amounts - metric
                    else draft.amounts + (metric to amount)))
            }, stringResource(R.string.amount_show), fill = true, enabled = editable)
    }
    DisplayUnitControls(draft, metric, editable, editor::change)
    if (plot) {
        SettingsSectionDivider()
        ScaleSection(draft, metric, inputs, editable, editor::change)
        AlertSection(draft, metric, inputs.alertRange, editable, editor::change)
    }
    if (metric.isCustom) {
        SettingsSectionDivider()
        customSource()
    }
    }
    if (page == SensorDetailPage.Appearance) {
    name()
    val defaultIcon = metric.panelIcon() ?: CockpitIcon.Gauge
    CtIconDropdown(stringResource(R.string.icon), draft.sensorIcon(metric), SensorIconChoices.let { if (defaultIcon in it) it else listOf(defaultIcon) + it },
        { icon ->
            val key = icon?.name ?: NoIcon
            editor.change(draft.copy(sensorIcons =
                if (icon == defaultIcon) draft.sensorIcons - metric else draft.sensorIcons + (metric to key)))
        }, enabled = editable,
        onReset = if (editable && metric in draft.sensorIcons) ({
            editor.change(draft.copy(sensorIcons = draft.sensorIcons - metric))
        }) else null, resetLabel = stringResource(R.string.reset_icon))
    ShortLabelField(draft, metric, inputs.method, editable, editor::change)
    SensorColorSetting(stringResource(R.string.color), draft.sensorColorOverride(metric, SensorColorChannel.Color),
        draft.palette.text ?: DefaultSensorArgb, editable, icon = CockpitIcon.Palette) {
        editor.change(draft.withSensorColor(metric, SensorColorChannel.Color, it))
    }
    if (plot && inputs.alertRange != null) AlertColorSetting(draft, metric, editable, editor::change)
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.place_label))
    ReadingTemplateControls(draft, editable, metric, editor::change)
    TextStateSection(draft, metric, editable, editor::change)
    textUnits()
    if (plot) {
        SettingsSectionDivider()
        SettingsSectionHeader(stringResource(R.string.gauge))
        SensorGaugeWidth(draft, metric, editable, editor::change)
        SettingsSectionDivider()
        SettingsSectionHeader(stringResource(R.string.page_chart))
        SensorChartLook(draft, metric, editable, editor::change)
    }
    }
    if (page == SensorDetailPage.Advanced) {
    measurement()
    // Audio by what each setting drives: everything, then its label and gauge, then its spectrum.
    if (metric == PanelMetric.Audio) {
        SettingsSectionHeader(stringResource(R.string.measurement))
        EqualizerIntervalVernier(draft.equalizerMillis, editable) { editor.change(draft.copy(equalizerMillis = it)) }
        SettingsSectionDivider()
        SettingsSectionHeader(stringResource(R.string.label_and_gauge))
        AudioLevelControls(draft, editable, editor::change)
    }
    if (plot) {
        SettingsSectionDivider()
        SettingsSectionHeader(stringResource(
            if (metric == PanelMetric.Audio) R.string.chart_equalizer else R.string.page_chart))
        SensorChartTiming(draft, metric, editable, editor::change)
    }
    sourceDetails?.let {
        SettingsSectionDivider()
        it()
    }
    }
    if (state.error == AppearanceError.Save) {
        ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.appearance_not_saved), stringResource(R.string.action_retry), editor::apply, actionEnabled = !state.saving)
    }
    if (state.error == AppearanceError.Conflict) {
        ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.profile_changed_elsewhere), stringResource(R.string.action_reload_profile), editor::reloadSaved, actionEnabled = !state.saving)
    }
    }
    }
    }
    }
}

/** This sensor's bar width; detent 0 follows the panel's gauge width. */
@Composable
private fun SensorGaugeWidth(draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val stored = draft.gaugeWidths[metric] ?: 0f
    val global = draft.globalGaugeWidth
    var preview by androidx.compose.runtime.remember(stored) { androidx.compose.runtime.mutableFloatStateOf(stored) }
    val globalNumber = stringResource(R.string.value_global_number)
    ds.cooltool.cockpit.component.vernier.Vernier(
        preview, { preview = if (it < 1f) 0f else it }, stringResource(R.string.gauge_width),
        range = ds.cooltool.cockpit.component.vernier.VernierRange(0f, GaugeWidthRange.last.toFloat()),
        default = 0f, step = .5f, enabled = enabled,
        // Same one-decimal half-step text as the panel's Gauge width.
        formatter = { v -> if (v == 0f) globalNumber.format("${"%.1f".format(global)}dp") else "${"%.1f".format(v)}dp" },
        rangeLabel = "${GaugeWidthRange.first} – ${GaugeWidthRange.last}dp",
        resetText = "${"%.1f".format(global)}dp",
        icon = CockpitIcon.Width,
        onValueChangeFinished = {
            if (preview != stored) change(draft.copy(gaugeWidths =
                if (preview == 0f) draft.gaugeWidths - metric else draft.gaugeWidths + (metric to preview)))
        },
    )
}

/**
 * Up to [ShortLabel.MaxLength] characters: the gauge caption and the text template's `{label}`. Input is clamped while
 * typing and stays local until the field is left; an empty field is not saved (the panel keeps the last valid label).
 */
@Composable
private fun ShortLabelField(
    draft: PanelAppearance, metric: PanelMetric, cpuMethod: CpuMethod?, enabled: Boolean,
    change: (PanelAppearance) -> Unit,
) {
    val default = draft.copy(shortLabels = draft.shortLabels - metric).shortLabel(metric, cpuMethod)
    val stored = draft.shortLabel(metric, cpuMethod)
    var text by androidx.compose.runtime.saveable.rememberSaveable(metric) {
        androidx.compose.runtime.mutableStateOf(stored)
    }
    val latest by androidx.compose.runtime.rememberUpdatedState(draft)
    val texts = rememberTextCommit {
        if (ShortLabel.isValid(text)) latest.withShortLabel(metric, text, default).takeIf { it != latest }?.let(change)
    }
    androidx.compose.runtime.LaunchedEffect(stored, texts.editing) { if (!texts.editing) text = stored }
    ds.cooltool.cockpit.component.CtTextField(text, { input -> texts.edit { text = ShortLabel.clamp(input) } },
        stringResource(R.string.short_label), texts.field(), enabled = enabled, mono = true, placeholder = default,
        keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions,
        error = if (ShortLabel.isValid(text)) null else stringResource(R.string.short_label_invalid, ShortLabel.MaxLength),
        onRestore = { texts.edit { text = default } })
}
