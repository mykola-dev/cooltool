package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.cockpit.component.vernier.Vernier
import ds.cooltool.cockpit.component.vernier.VernierRange
import ds.cooltool.designsystem.SettingsSectionDivider
import ds.cooltool.designsystem.SettingsSectionHeader
import ds.cooltool.metrics.*
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

/** The sensor's own unit as the units selector names it: `dBm`, `°C`, `bars`, never "native". */
@Composable
internal fun nativeUnitLabel(unit: MetricUnit): String = when (unit) {
    MetricUnit.Bars -> stringResource(R.string.unit_bars)
    MetricUnit.Bytes -> stringResource(R.string.value_auto)
    else -> unit.symbol.trim()
}

/** One segmented choice between the sensor's own unit and its alternatives (see [displayUnitOptions]). */
@Composable
internal fun DisplayUnitControls(
    draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    val options = displayUnitOptions(metric, draft.registry)
    if (options.isEmpty()) return
    val native = draft.registry.customSensor(metric)?.let { sensor ->
        sensor.recipe?.suffix?.trim()?.ifEmpty { null } ?: stringResource(R.string.unit_value)
    } ?: nativeUnitLabel(draft.registry[metric].unit)
    UnitsSelector(options.map { it to (it?.label ?: native) }, draft.displayUnits[metric], enabled) { unit ->
        change(draft.copy(displayUnits = if (unit == null) draft.displayUnits - metric else draft.displayUnits + (metric to unit)))
    }
}

/** Shared look of every units choice, including the CPU method's raw/percent text. */
@Composable
internal fun <T> UnitsSelector(options: List<Pair<T, String>>, selected: T, enabled: Boolean, select: (T) -> Unit) {
    CtSegmented(options.map { (value, label) -> CtSegment(value, label) }, selected,
        { if (it != selected) select(it) }, stringResource(R.string.units), fill = true, enabled = enabled)
}

/** The Scale section: the bounds the user may set ([ScaleControls]); nothing when none apply. */
@Composable
internal fun ScaleSection(
    draft: PanelAppearance, metric: PanelMetric, inputs: SensorControlInputs,
    enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    val cpuScale = metric == PanelMetric.CpuSystem &&
        inputs.method?.let { it.unit != MetricUnit.Percent } == true
    if (scalePolicy(metric)?.adjustable != true && !cpuScale) return
    SettingsSectionHeader(stringResource(R.string.scale))
    ScaleControls(draft, metric, inputs, enabled, change)
    SettingsSectionDivider()
}

/**
 * The Alert section of a numeric sensor with a known scale: Alert below and Alert above wheels,
 * each with an Off detent past its end of the scale, and the Alert color (inactive while both
 * are Off).
 */
@Composable
internal fun AlertSection(
    draft: PanelAppearance, metric: PanelMetric, range: PlotRange?,
    enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    if (!supportsPlot(metric, draft.registry)) return
    if (range == null) {
        // A custom sensor has no scale until its Minimum and Maximum are set; say so instead of hiding.
        if (!metric.isCustom) return
        SettingsSectionHeader(stringResource(R.string.alert))
        ds.cooltool.cockpit.component.CtHelp(stringResource(R.string.alert_needs_range))
        return
    }
    val alert = draft.alert(metric)
    val default = defaultAlert(metric)
    val stops = alertStops(metric, range, draft.registry[metric].unit)
    SettingsSectionHeader(stringResource(R.string.alert))
    ScaleVernier(stringResource(R.string.alert_below), metric, alert.below, stops.filter { stop -> alert.above.let { it == null || stop < it } },
        autoValue = null, default = default.below, off = OffDetent.Start, enabled = enabled, unit = draft.displayUnits[metric],
        icon = ds.cooltool.cockpit.icon.CockpitIcon.AlignBottom) { change(draft.withAlert(metric, alert.copy(below = it))) }
    ScaleVernier(stringResource(R.string.alert_above), metric, alert.above, stops.filter { stop -> alert.below.let { it == null || stop > it } },
        autoValue = null, default = default.above, off = OffDetent.End, enabled = enabled, unit = draft.displayUnits[metric],
        icon = ds.cooltool.cockpit.icon.CockpitIcon.AlignTop) { change(draft.withAlert(metric, alert.copy(above = it))) }
}

/** The Alert color, on Appearance; inactive while both alerts are Off. */
@Composable
internal fun AlertColorSetting(draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    ds.cooltool.designsystem.SensorColorSetting(stringResource(R.string.style_alert_color), draft.sensorColorOverride(metric, SensorColorChannel.Alert),
        draft.palette.alertArgb(), enabled && !draft.alert(metric).off, icon = ds.cooltool.cockpit.icon.CockpitIcon.Alert) {
        change(draft.withSensorColor(metric, SensorColorChannel.Alert, it))
    }
}

/** Where a wheel's Off detent (a null value) sits: before the lowest or after the highest value. */
private enum class OffDetent { Start, End }

/**
 * Gauge and chart bounds, only where the app cannot know them. A bound with a well-known or
 * measured default starts at an Auto detent. A fixed minimum gets no wheel.
 */
@Composable
internal fun ScaleControls(
    draft: PanelAppearance, metric: PanelMetric, inputs: SensorControlInputs,
    enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    if (metric == PanelMetric.CpuSystem) {
        CpuLoadScale(draft, inputs.method, enabled, change)
        return
    }
    val policy = scalePolicy(metric)?.takeIf { it.adjustable } ?: return
    val custom = draft.ranges[metric]
    val auto = if (policy.auto) inputs.autoRange ?: policy.suggested else null
    val shown = custom ?: auto ?: policy.suggested
    fun store(range: PlotRange?) = change(draft.copy(ranges =
        if (range == null || range == auto) draft.ranges - metric else draft.ranges + (metric to range)))
    if (policy.fixedMinimum == null) {
        ScaleVernier(stringResource(R.string.minimum), metric, if (custom == null && auto != null) null else shown.minimum,
            policy.minimumStops.filter { it < shown.maximum }, autoValue = auto?.minimum,
            default = policy.suggested.minimum.takeIf { auto == null }, enabled = enabled, unit = draft.displayUnits[metric],
            icon = ds.cooltool.cockpit.icon.CockpitIcon.AlignBottom) { minimum ->
            val value = minimum ?: auto?.minimum ?: return@ScaleVernier
            policy.withMinimum(shown, value)?.let(::store)
        }
    }
    ScaleVernier(stringResource(R.string.maximum), metric, if (custom == null && auto != null) null else shown.maximum,
        policy.maximumStops.filter { it > (policy.fixedMinimum ?: shown.minimum) }, autoValue = auto?.maximum,
        default = policy.suggested.maximum.takeIf { auto == null }, enabled = enabled, unit = draft.displayUnits[metric],
        icon = ds.cooltool.cockpit.icon.CockpitIcon.AlignTop) { maximum ->
        val value = maximum ?: auto?.maximum ?: return@ScaleVernier
        policy.withMaximum(shown, value)?.let(::store)
    }
}

/**
 * System load's 100% reference in tasks; Auto is the online core count. Percent-native CPU
 * methods have no wheel.
 */
@Composable
private fun CpuLoadScale(draft: PanelAppearance, method: CpuMethod?, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    if (method == null || method.unit == MetricUnit.Percent) return
    val cores = Runtime.getRuntime().availableProcessors().toDouble()
    val stored = draft.cpuRanges[method]?.maximum
    val words = ds.cooltool.panel.readingWords()
    ScaleVernier(stringResource(R.string.maximum), PanelMetric.CpuSystem, stored, (1..128).map { it.toDouble() }, autoValue = cores,
        default = null, enabled = enabled, format = { words.tasks(NumberFormat.getNumberInstance().format(it), it) },
        icon = ds.cooltool.cockpit.icon.CockpitIcon.AlignTop) { maximum ->
        change(draft.copy(cpuRanges = if (maximum == null) draft.cpuRanges - method
            else draft.cpuRanges + (method to PlotRange(0.0, maximum))))
    }
}

/**
 * A wheel over [detents] with at most one null detent: Auto first (with [autoValue]) or Off at
 * [off]. [value] null selects it; an off-grid stored value gets its own detent. [default] null
 * resets to the null detent. The caption under the title shows the wheel's own limits.
 */
@Composable
private fun ScaleVernier(
    title: String, metric: PanelMetric, value: Double?, detents: List<Double>, autoValue: Double?, default: Double?,
    enabled: Boolean, unit: DisplayUnit? = null, format: (Double) -> String = { formatScale(metric, it, unit) }, off: OffDetent? = null,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null, select: (Double?) -> Unit,
) {
    val auto = autoValue != null
    val offText = stringResource(R.string.value_off)
    val autoText = stringResource(R.string.value_auto_number)
    if (detents.isEmpty() && value == null) return
    val stops: List<Double?> = remember(value, detents, auto, off) {
        val numbers = (detents + listOfNotNull(value)).distinct().sorted()
        when {
            auto || off == OffDetent.Start -> listOf(null) + numbers
            off == OffDetent.End -> numbers + null
            else -> numbers
        }
    }
    var index by remember(stops) { mutableStateOf(stops.indexOf(value).coerceAtLeast(0)) }
    val resetIndex = (if (default == null) stops.indexOf(null) else stops.indexOf(default)).takeIf { it >= 0 }
    val numbers = stops.filterNotNull()
    Vernier(
        index.toFloat(), { index = it.roundToInt().coerceIn(0, stops.lastIndex) }, title,
        range = VernierRange(0f, stops.lastIndex.toFloat()),
        default = resetIndex?.toFloat(),
        formatter = { stops[it.roundToInt().coerceIn(0, stops.lastIndex)]?.let(format)
            ?: if (off != null) offText else autoText.format(format(autoValue ?: 0.0)) },
        enabled = enabled, pxPerStep = 20.dp, icon = icon,
        rangeLabel = "${format(numbers.first())} – ${format(numbers.last())}",
        onValueChangeFinished = { if (stops[index] != value) select(stops[index]) },
    )
}

/**
 * Scale values in the most readable unit. Rates stay in KiB/s below 10 000 KiB/s, then whole
 * MiB/s (19 MiB/s, not 19.53), matching the wheel's detents.
 */
internal fun formatScale(metric: PanelMetric, value: Double, unit: DisplayUnit? = null): String {
    fun number(v: Double, decimals: Int) = NumberFormat.getNumberInstance()
        .apply { maximumFractionDigits = decimals }.format(if (v == 0.0) 0.0 else v)
    if (value == 0.0) return "0"
    if (unit == DisplayUnit.Dbfs) return "${number(percentDbfs(value), 0)} dBFS"
    return when (if (metric.isCustom) MetricUnit.Scalar else MetricCatalog[metric].unit) {
        MetricUnit.Bytes -> formatBytes(value, java.util.Locale.getDefault())
        MetricUnit.MiB -> if (abs(value) >= 1024) "${number(value / 1024, 2)} GiB" else "${number(value, 0)} MiB"
        MetricUnit.KiBPerSecond -> if (abs(value) >= 10_000) "${number(value / 1024, 0)} MiB/s" else "${number(value, 0)} KiB/s"
        MetricUnit.Volts -> "${number(value, 2)} V"
        MetricUnit.Celsius -> "${number(value, 0)} °C"
        MetricUnit.Milliamps -> "${number(value, 0)} mA"
        MetricUnit.MHz -> "${number(value, 0)} MHz"
        MetricUnit.Dbm -> "${number(value, 0)} dBm"
        // Audio detents fall well below 1%: keep two significant digits there.
        MetricUnit.Percent -> "${number(value, if (abs(value) >= 10) 0 else
            maxOf(1, 1 - kotlin.math.floor(kotlin.math.log10(abs(value))).toInt()))}%"
        MetricUnit.Bars -> "${number(value, 0)}/4"
        else -> number(value, 1)
    }
}
