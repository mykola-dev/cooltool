package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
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

/** Already scoped to one stable ID; never a second sensor dropdown. */
@Composable
internal fun SensorAppearanceControls(
    metric: PanelMetric, state: AppearanceEditState, editor: AppearanceEditor,
    inputs: SensorControlInputs, enabled: Boolean,
    initialPage: SensorDetailPage = SensorDetailPage.General,
    status: @Composable () -> Unit = {},
    /** Permission requests and source choices, directly under the switch. */
    source: @Composable () -> Unit = {},
    /** Extra units choice for the text label (the CPU method's raw/percent text). */
    textUnits: @Composable () -> Unit = {},
    /** Interval and source details, the page's last section. */
    measurement: @Composable () -> Unit = {},
    /** Sensor-kind-specific settings after the shared ones (a custom sensor's source). */
    advanced: @Composable () -> Unit = {},
    /** The first field of Appearance (a custom sensor's Name). */
    name: @Composable () -> Unit = {},
    onEnabledChange: (Boolean) -> Unit = {},
) {
    val draft = state.draft ?: return
    if (metric !in draft.registry) return
    val context = LocalContext.current
    fun initialColor(next: PanelAppearance, included: Boolean): PanelAppearance {
        val remembered = metric in draft.gauges || metric in draft.visibleMetrics
        if (!included || remembered) return next
        return next.withInitialSensorColor(metric, SwatchPalette.load(context).filter { it shr 24 == 0xFFL }.randomOrNull())
    }
    val editable = enabled && state.error != AppearanceError.Conflict && (!state.saving || editor.liveSave)
    val on = metric !in draft.disabledMetrics
    // Availability describes the last attempt, including Disabled. Enabling must allow a fresh attempt.
    val onlyChart = draft.charts.size == 1 && draft.charts.single().source == metric.chartSource() &&
        draft.visibleMetrics.isEmpty() && draft.gauges.isEmpty()
    val plot = supportsPlot(metric, draft.registry)
    val pages = SensorDetailPage.entries.filter { plot || it == SensorDetailPage.General || it == SensorDetailPage.Label }
    var page by rememberSaveable(metric) { mutableStateOf(initialPage.takeIf { it in pages } ?: SensorDetailPage.General) }
    androidx.compose.runtime.LaunchedEffect(pages) { if (page !in pages) page = SensorDetailPage.General }
    Column(Modifier.fillMaxSize()) {
    ds.cooltool.cockpit.component.CtTabs(pages.map { item ->
        stringResource(item.title) + if (when (item) {
            SensorDetailPage.Label -> metric in draft.visibleMetrics
            SensorDetailPage.Gauge -> metric in draft.gauges
            SensorDetailPage.Chart -> draft.charts.any { it.source == metric.chartSource() }
            else -> false
        }) " ●" else ""
    }, pages.indexOf(page).coerceAtLeast(0), { page = pages[it] },
        modifier = Modifier.cockpitTabBar(), enabled = editable)
    val scroll = ds.cooltool.custom.LocalSettingsScroll.current ?: rememberScrollState()
    ds.cooltool.cockpit.component.CtSettingsColumn(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = LocalBottomBarInset.current),
        spacing = 12.dp, obscuredBottom = LocalBottomBarInset.current,
    ) {
    status()
    val tabState = rememberSaveableStateHolder()
    tabState.SaveableStateProvider(page.name) {
    if (page == SensorDetailPage.General) {
    AppearanceToggle(stringResource(R.string.sensor_enabled), on, editable && (!on || !onlyChart)) {
        editor.change(draft.withSensorEnabled(metric, it))
        onEnabledChange(it)
    }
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
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.appearance))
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
    if (plot) {
        SettingsSectionDivider()
        ScaleSection(draft, metric, inputs, editable, editor::change)
        AlertSection(draft, metric, inputs.alertRange, editable, editor::change)
    }
    advanced()
    measurement()
    }
    if (page == SensorDetailPage.Label) {
    AppearanceToggle(stringResource(R.string.show_text_label), metric in draft.visibleMetrics, editable) {
        editor.change(initialColor(draft.withVisibility(metric, it), included = it))
    }
    ReadingTemplateControls(draft, editable, metric, editor::change)
    TextStateSection(draft, metric, editable, editor::change)
    textUnits()
    }
    if (page == SensorDetailPage.Gauge && plot) {
    if (supportsPlot(metric, draft.registry)) {
        AppearanceToggle(stringResource(R.string.show_gauge), metric in draft.gauges, editable) {
            editor.change(initialColor(draft.withGauge(metric, it), included = it))
        }
        SensorGaugeWidth(draft, metric, editable, editor::change)
        if (metric == PanelMetric.Audio) {
            SettingsSectionDivider()
            AudioLevelControls(draft, editable, editor::change)
        }
    }
    }
    if (page == SensorDetailPage.Chart && plot) SensorChartControls(draft, metric, editable, editor::change)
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
