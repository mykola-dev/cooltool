package ds.cooltool

import androidx.compose.runtime.*
import ds.cooltool.access.runtime.AccessGate
import ds.cooltool.access.runtime.LocalAccess
import ds.cooltool.custom.CustomPreview
import ds.cooltool.custom.CustomNameField
import ds.cooltool.custom.CustomSensorControls
import ds.cooltool.engine.*
import ds.cooltool.metrics.*

/** One sensor's reading plus the measured total its Auto bounds and percent text need. */
internal fun sensorSnapshot(metric: PanelMetric, reading: MetricSample, cpuMethod: CpuMethod? = null): PanelSnapshot {
    val total = capacityMetric(metric)?.let { total -> reading.capacity?.let { total to MetricSample.number(it, 0) } }
    return PanelSnapshot(readings = mapOf(metric to reading) + listOfNotNull(total),
        cpuMethod = cpuMethod ?: reading.cpuMethod ?: CpuMethod.KernelTime)
}

/** Only changes affecting controls should invalidate the sensor form. */
internal data class SensorControlInputs(
    val method: CpuMethod?,
    val missingAccess: ds.cooltool.access.Access?,
    val autoRange: PlotRange?,
    val alertRange: PlotRange?,
)

internal fun State<MetricSample>.controlInputs(metric: PanelMetric, draft: PanelAppearance) =
    derivedStateOf(structuralEqualityPolicy()) {
        val reading = value
        val readings = sensorSnapshot(metric, reading).readings
        SensorControlInputs(reading.cpuMethod, reading.missingAccess,
            autoPlotRange(metric, readings), plotRange(metric, readings, draft))
    }

/**
 * One scroll surface: the switch with the sensor's source choices, then appearance, then the
 * measurement section. The host owns the single inspection subscription. Built-in and custom
 * sensors share every control; a custom sensor adds its source editor.
 */
@Composable
internal fun SensorSettingsScreen(
    metric: PanelMetric, appearance: AppearanceEditState, appearanceEditor: AppearanceEditor,
    sampling: SamplingEditState, samplingEditor: SamplingEditor, enabled: Boolean,
    /** Active GNSS follows the GNSS sensor's switch. */
    setActiveGnss: (Boolean) -> Unit,
    /** Collected once by the host, which also shows it in the top bar. */
    reading: State<MetricSample>,
    initialPage: SensorDetailPage = SensorDetailPage.Sensor,
    status: @Composable () -> Unit = {},
    selectDocument: () -> Unit = {},
    /** Opens Sensors › Defaults, where the Process run interval lives. */
    openGeneral: () -> Unit = {},
    previewCustom: suspend (CustomSensor) -> CustomPreview = { CustomPreview(MetricSample.unavailable("No preview", Brief.Unsupported)) },
) {
    val draft = appearance.draft ?: appearance.saved ?: return
    val registry = draft.registry
    if (metric !in registry) return
    val inputs by remember(reading, metric, draft) { reading.controlInputs(metric, draft) }
    val access = LocalAccess.current
    // What this sensor needs with its current choices, plus whatever its last reading says is missing.
    val needs = (sampling.draft ?: sampling.saved)?.let { accessRequirements(metric, it, registry) }.orEmpty() +
        listOfNotNull(inputs.missingAccess)
    val on = metric !in draft.disabledMetrics
    val customSession = ds.cooltool.custom.LocalCustomEdits.current
    // Keep an incomplete custom definition while its General tab is out of composition.
    val customFields = remember(metric, customSession.resets) {
        registry.customSensor(metric)?.let { mutableStateOf(ds.cooltool.custom.CustomFields.from(it, draft.ranges[metric])) }
    }
    val pending = customFields?.value?.errors()?.isNotEmpty() == true
    LaunchedEffect(metric, pending) {
        customSession.pending = if (pending) metric else customSession.pending.takeUnless { it == metric }
    }
    DisposableEffect(metric) { onDispose { if (customSession.pending == metric) customSession.pending = null } }
    if (metric == PanelMetric.Clock) ClockCadenceFollowsText(sampling, samplingEditor)
    SensorAppearanceControls(metric, appearance, appearanceEditor, inputs, enabled, initialPage,
        status = status,
        source = {
            if (metric == PanelMetric.Audio) EqualizerControls(draft, enabled, appearanceEditor::change, general = true)
            else {
                if (on) AccessGate(needs, enabled = enabled)
                SensorSourceControls(sampling, samplingEditor, metric, enabled)
            }
        },
        textUnits = { if (metric == PanelMetric.CpuSystem) CpuUnitsControls(sampling, samplingEditor, enabled) },
        measurement = { if (metric != PanelMetric.Audio) SensorMeasurementControls(sampling, samplingEditor, metric, reading, enabled, registry, openGeneral) },
        sourceDetails = if (metric == PanelMetric.Audio) null else ({ SensorSourceDetails(sampling, metric, reading, registry) }),
        customSource = {
            if (metric.isCustom) CustomSensorControls(metric, appearance, appearanceEditor, enabled, selectDocument, previewCustom, customFields)
        },
        name = { if (metric.isCustom) CustomNameField(metric, appearance, appearanceEditor, enabled) },
        // Switching on asks for what is missing right away; refused, the sensor stays on and the gate shows.
        // Active GNSS asks for location itself.
        onEnabledChange = { switchedOn ->
            if (metric == PanelMetric.GnssSatellites) setActiveGnss(switchedOn)
            else if (switchedOn) access?.requestFor?.invoke(metric)
        },
    )
}

/**
 * When the clock pattern starts or stops showing seconds, its interval follows:
 * Global with seconds, 30 s without. Opening the page changes nothing; the slider stays free.
 */
@Composable
private fun ClockCadenceFollowsText(sampling: SamplingEditState, editor: SamplingEditor) {
    val settings = sampling.draft ?: return
    val seconds = ClockPatterns.showsSeconds(settings.clockPattern)
    val latest by rememberUpdatedState(settings)
    var previous by remember { mutableStateOf(seconds) }
    LaunchedEffect(seconds) {
        if (seconds != previous) editor.change(latest.withClockCadence(seconds))
        previous = seconds
    }
}
