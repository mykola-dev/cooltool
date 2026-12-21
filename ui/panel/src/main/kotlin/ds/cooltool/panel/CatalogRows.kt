package ds.cooltool.panel

import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import ds.cooltool.metrics.*

fun formatMetricValue(
    metric: PanelMetric, value: MetricValue, words: ReadingWords, registry: SensorRegistry = SensorRegistry.BuiltIn,
): String = when (value) {
    is MetricValue.Label ->
        if (TextStates.of(metric) != null) TextStates.rename(metric, value.text, emptyMap(), words::state) else value.text
    is MetricValue.Satellites -> "${value.used}/${value.visible}"
    is MetricValue.Clock -> value.text
    is MetricValue.Number -> {
        val recipe = registry.customSensor(metric)?.recipe
        recipe?.stateText(value.value)?.let { return it }
        val unit = registry[metric].unit
        if (recipe == null && unit == MetricUnit.Bytes) return formatBytes(value.value, words.locale)
        val number = formatReadingNumber(if (value.value == 0.0) 0.0 else value.value,
            words.locale, recipe?.decimals ?: defaultDecimals(unit))
        if (recipe != null) number + if (recipe.suffix.isEmpty()) "" else " ${recipe.suffix}"
        else when (unit) {
            MetricUnit.Percent -> "$number%"
            MetricUnit.Celsius -> "$number °C"
            MetricUnit.Volts -> "$number V"
            MetricUnit.Milliamps -> "$number mA"
            MetricUnit.MiB -> "$number MiB"
            MetricUnit.KiBPerSecond -> "$number KiB/s"
            MetricUnit.MHz -> "$number MHz"
            MetricUnit.Dbm -> "$number dBm"
            MetricUnit.Bars -> "$number/4"
            MetricUnit.Tasks -> words.tasks(number, value.value)
            else -> number
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun CatalogRows(snapshot: State<PanelSnapshot>, appearance: PanelAppearance, compact: Boolean) {
    if (!compact) {
        val metrics = appearance.order.filter { it in appearance.visibleMetrics }
        Column { metrics.forEach { MetricText(it, snapshot, false, appearance) } }
    } else Column(
        // Overflowing text stops at the label block's content edge; the outline may reach past it.
        Modifier.clipOutlineOutset(appearance),
        verticalArrangement = Arrangement.spacedBy(appearance.textSpacingDp.dp),
    ) {
            appearance.rows(false).forEach { row ->
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).height(IntrinsicSize.Min)) {
                    val starts = appearance.labelColumnStarts(row)
                    row.forEachIndexed { index, metric ->
                        val width = appearance.labelSpanWidthDp(starts[index], appearance.labelCells(metric)).dp
                        // A card's own Space cells are part of its width; the row's last card may
                        // also continue into the empty cells after it, up to the panel's edge.
                        Box(
                            if (index == row.lastIndex) Modifier.widthIn(min = width).fillMaxHeight()
                            // Text stops at the next column; its outline may reach left, up and down.
                            else Modifier.width(width).fillMaxHeight().clipOutlineOutset(appearance, end = false),
                            contentAlignment = Alignment.CenterStart,
                        ) { MetricText(metric, snapshot, true, appearance) }
                    }
                }
            }
    }
}

@Composable
private fun MetricText(metric: PanelMetric, snapshot: State<PanelSnapshot>, compact: Boolean, appearance: PanelAppearance,
    modifier: Modifier = Modifier) {
    val words = readingWords()
    val reading = snapshot.panelReading(metric)
    val color = Color(appearance.sensorArgb(metric, reading))
    val style = LocalTextStyle.current
    val shadow = style.shadow?.let { it.copy(color = it.color.copy(alpha = it.color.alpha * color.alpha)) }
    val title = words.title(metric, appearance.registry).let { if (metric == PanelMetric.CpuSystem) it else reading.cpuMethod?.let(words::method) ?: it }
    val full = "$title: ${readingValue(metric, reading, words, false, appearance)}"
    val semantics = Modifier.clearAndSetSemantics {
        text = AnnotatedString(full + (reading.cpuMethod?.let { "; ${words.method(it)}" }
            ?: reading.memoryMethod?.let { "; ${words.method(it)}" } ?: ""))
    }
    if (!compact) PanelOutlinedText(appearance, modifier.then(semantics)) { layer, outline ->
        Text(full, layer, softWrap = false, maxLines = 1,
            overflow = if (appearance.textOutlineDp > 0f) TextOverflow.Visible else TextOverflow.Clip,
            color = if (outline != null) appearance.textOutlineColor() else color,
            style = outline?.style(style) ?: style.copy(shadow = shadow))
    }
    // With an outline, text draws past its own box (the cell clips it) so the stroke left of the
    // first glyph or icon is not cut at the text's edge.
    else SensorLabelText(metric, reading, appearance, words, color, style.copy(shadow = shadow), modifier.then(semantics),
        overflow = if (appearance.textOutlineDp > 0f) TextOverflow.Visible else TextOverflow.Clip)
}

/** Inline-content id of a label's icon. */
private const val IconId = "sensor-icon"

/**
 * A compact label rendered from its template, with the icon inline at its `{icon}` position.
 * Shared by the live panel and the layout editor so both draw the same text.
 */
@Composable
fun SensorLabelText(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords,
    color: Color, style: TextStyle, modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    /** Icon size relative to the font; display faces with tall line boxes need less than the panel's. */
    iconScale: Float = 1f,
) {
    val (text, inline) = sensorLabel(metric, reading, appearance, words, color, style, iconScale)
    PanelOutlinedText(appearance, modifier) { layer, outline ->
        // The icon draws its own outline; the outline copy keeps only its space.
        if (outline != null) Text(text, layer, color = appearance.textOutlineColor(), style = outline.style(style), softWrap = false,
            maxLines = 1, overflow = overflow, textAlign = textAlign,
            inlineContent = inline.mapValues { InlineTextContent(it.value.placeholder) { } })
        else Text(text, layer, color = color, style = style, softWrap = false, maxLines = 1, overflow = overflow,
            textAlign = textAlign, inlineContent = inline, onTextLayout = onTextLayout)
    }
}

/** The annotated label and its inline icon content, for callers that lay text out themselves. */
fun sensorLabel(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords,
    color: Color, style: TextStyle, iconScale: Float = 1f,
): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val label = labelText(metric, reading, appearance, words)
    val icon = appearance.sensorIcon(metric)?.takeIf { label.icon }
    if (icon == null) return AnnotatedString(label.textOnly()) to emptyMap()
    val text = buildAnnotatedString {
        append(label.before); appendInlineContent(IconId, " "); append(label.after)
    }
    // The gap is part of the icon's box, on the sides that have text; the icon sits at the far edge.
    val gap = appearance.iconSpacingPercent / 100f
    val gapBefore = if (label.before.isNotEmpty()) gap else 0f
    val gapAfter = if (label.after.isNotEmpty()) gap else 0f
    val alignment = when {
        gapBefore > 0f && gapAfter == 0f -> Alignment.CenterEnd
        gapBefore > 0f -> Alignment.Center
        else -> Alignment.CenterStart
    }
    val inline = mapOf(IconId to InlineTextContent(
        Placeholder(
            TextUnit((LabelIconEm + gapBefore + gapAfter) * iconScale, TextUnitType.Em),
            TextUnit(LabelIconEm * iconScale, TextUnitType.Em),
            PlaceholderVerticalAlign.TextCenter,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = alignment) {
            LabelIcon(icon, color, style.fontSize * iconScale, shadow = style.shadow,
                outlinePx = with(LocalDensity.current) { appearance.textOutlineDp.dp.toPx() },
                outlineColor = appearance.textOutlineColor())
        }
    })
    return text to inline
}

/** Compact label as drawn: icon (or null) and the text without it. */
fun labelParts(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords,
): Pair<ds.cooltool.cockpit.icon.CockpitIcon?, String> {
    val label = labelText(metric, reading, appearance, words)
    val icon = appearance.sensorIcon(metric)?.takeIf { label.icon }
    return icon to if (icon == null) label.textOnly() else label.before + label.after
}

/** A label's value split from its unit; [label] is the sensor's short label (`{label}`). */
data class ReadingParts(val value: String, val units: String, val label: String)

fun readingParts(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords, compact: Boolean = true,
): ReadingParts {
    val label = appearance.shortLabel(metric, reading.cpuMethod)
    val ready = reading.state.hasReading
    if (!ready || reading.value == null) {
        return ReadingParts(readingValue(metric, reading, words, compact, appearance), "", label)
    }
    val (value, units) = formatSampleParts(metric, reading, words, appearance.registry, appearance.displayUnits[metric],
        appearance.percentRange(metric, reading))
    // Renames are keyed by the state as reported, so they start from the raw text, not the translated one.
    val state = (reading.value as? MetricValue.Label)?.text
    val rewritten = if (state != null && TextStates.of(metric) != null)
        TextStates.rename(metric, state, appearance.textStates[metric].orEmpty(), words::state) else value
    return ReadingParts(rewritten, units, label)
}

/**
 * A label's text around its `{icon}` ([icon] false: the template has none, all text is [before]).
 * Whitespace next to the icon is dropped; icon spacing separates it from the text instead.
 */
internal data class LabelText(val before: String, val icon: Boolean, val after: String) {
    /** Without a drawn icon: text on both sides keeps one space between them. */
    fun textOnly(): String = if (before.isNotEmpty() && after.isNotEmpty()) "$before $after" else before + after
}

internal fun labelText(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords, compact: Boolean = true,
): LabelText {
    val parts = ReadingTemplate.parts(appearance.readingTemplates[metric] ?: appearance.defaultTemplate(metric))
    val values = readingParts(metric, reading, appearance, words, compact)
    fun text(parts: List<ReadingTemplate.Part>) = parts.joinToString("") {
        when (it) {
            is ReadingTemplate.Part.Text -> it.text
            ReadingTemplate.Part.Value -> values.value
            ReadingTemplate.Part.Units -> values.units
            ReadingTemplate.Part.Label -> values.label
            ReadingTemplate.Part.Icon -> ""
            is ReadingTemplate.Part.Pattern -> "{${it.pattern}}"
        }
    }
    val icon = parts.indexOf(ReadingTemplate.Part.Icon)
    if (icon < 0) return LabelText(text(parts), icon = false, after = "")
    return LabelText(text(parts.subList(0, icon)).trimEnd(), icon = true, text(parts.subList(icon + 1, parts.size)).trimStart())
}

/** Text without the icon. An explicit template applies to both forms; untouched full labels read "Title: value". */
fun formatReadingText(
    metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords, compact: Boolean,
): String = if (compact || metric in appearance.readingTemplates)
    labelText(metric, reading, appearance, words, compact).textOnly()
    else "${words.title(metric, appearance.registry)}: ${readingValue(metric, reading, words, false, appearance)}"

/** What a screen reader says for a sensor label: "Title: text", the text as drawn without the icon. */
fun spokenLabel(metric: PanelMetric, reading: MetricSample, appearance: PanelAppearance, words: ReadingWords): String =
    "${words.title(metric, appearance.registry)}: ${formatReadingText(metric, reading, appearance, words, compact = true)}"

/** Panel text precision: whole MiB, dBm and bars; centivolts; otherwise one decimal. */
private fun defaultDecimals(unit: MetricUnit) = when (unit) {
    MetricUnit.Volts -> 2
    MetricUnit.Dbm, MetricUnit.Bars, MetricUnit.MiB -> 0
    else -> 1
}

private fun readingValue(
    metric: PanelMetric, reading: MetricSample, words: ReadingWords, compact: Boolean, appearance: PanelAppearance,
): String = when (reading.state) {
    // A value older than its interval shows as normal: no mark, no awaiting text (only the sensor page says Stale).
    SampleState.Ready, SampleState.Stale -> reading.value?.let { appearance.formatReading(metric, reading, words) } ?: "—"
    SampleState.Waiting -> if (compact) "…" else words.waiting
    SampleState.Unavailable -> appearance.registry.errorText(metric) ?: if (compact) "—" else words.unavailable
    SampleState.PermissionRequired -> appearance.registry.errorText(metric) ?: if (compact) "—" else words.permissionRequired
}

/** The reading in the sensor's chosen text unit, without template or icon. */
fun PanelAppearance.formatReading(metric: PanelMetric, sample: MetricSample, words: ReadingWords): String =
    formatSampleValue(metric, sample, words, registry, displayUnits[metric], percentRange(metric, sample))

fun formatSampleValue(
    metric: PanelMetric, sample: MetricSample, words: ReadingWords, registry: SensorRegistry = SensorRegistry.BuiltIn,
    unit: DisplayUnit? = null, percentRange: PlotRange? = null,
): String =
    if (metric == PanelMetric.CpuSystem && sample.cpuShowRaw) {
        formatCpuRaw(sample, words) ?: "—"
    } else if (unit != null) convertedParts(sample, unit, registry[metric].unit, words, percentRange).let { (value, units) ->
        if (units.isEmpty() || units == "%") value + units else "$value $units"
    } else sample.value?.let {
        formatMetricValue(metric, it, words, registry)
    } ?: "—"

fun formatCpuRaw(sample: MetricSample, words: ReadingWords): String? = sample.cpuRawValue?.let { raw ->
    when (sample.cpuMethod?.unit) {
        MetricUnit.MHz -> formatMetricValue(PanelMetric.CpuFrequency, MetricValue.Number(raw), words)
        MetricUnit.Tasks -> words.tasks(formatReadingNumber(raw, words.locale, 2), raw)
        else -> formatMetricValue(PanelMetric.CpuSystem, MetricValue.Number(raw), words)
    }
}

/** Compact unit text appended by `{units}`. */
fun unitText(unit: MetricUnit, words: ReadingWords): String =
    if (unit == MetricUnit.Tasks) " " + words.tasksUnit else unit.symbol

/** The reading split into its value and compact unit; the full form stays [formatSampleValue]. */
fun formatSampleParts(
    metric: PanelMetric, sample: MetricSample, words: ReadingWords, registry: SensorRegistry = SensorRegistry.BuiltIn,
    unit: DisplayUnit? = null, percentRange: PlotRange? = null,
): Pair<String, String> {
    if (unit != null) return convertedParts(sample, unit, registry[metric].unit, words, percentRange)
    if (metric == PanelMetric.CpuSystem && sample.cpuShowRaw) {
        val raw = sample.cpuRawValue ?: return "—" to ""
        val unit = sample.cpuMethod?.unit ?: MetricUnit.Percent
        val number = formatReadingNumber(raw, words.locale, if (unit == MetricUnit.Tasks) 2 else 1)
        return number to unitText(unit, words)
    }
    val value = sample.value ?: return "—" to ""
    return when (value) {
        is MetricValue.Number -> {
            val recipe = registry.customSensor(metric)?.recipe
            recipe?.stateText(value.value)?.let { return it to "" }
            val unit = registry[metric].unit
            if (recipe == null && unit == MetricUnit.Bytes) return formatByteParts(value.value, words.locale)
            val number = formatReadingNumber(if (value.value == 0.0) 0.0 else value.value,
                words.locale, recipe?.decimals ?: defaultDecimals(unit))
            number to (recipe?.suffix ?: unitText(unit, words))
        }
        else -> formatMetricValue(metric, value, words, registry) to ""
    }
}

/**
 * A native reading in a chosen [DisplayUnit]. Percent is the position in [percentRange] (or of the
 * measured total the monitor attached); without either there is no percentage, never a made-up zero.
 */
private fun convertedParts(
    sample: MetricSample, unit: DisplayUnit, native: MetricUnit, words: ReadingWords, percentRange: PlotRange?,
): Pair<String, String> {
    val value = sample.plotValue() ?: (sample.value as? MetricValue.Number)?.value ?: return "—" to ""
    fun format(number: Double, decimals: Int) =
        formatReadingNumber(if (number == 0.0) 0.0 else number, words.locale, decimals)
    return when (unit) {
        // Data usage counts bytes; RAM and storage count MiB.
        DisplayUnit.MiB -> format(if (native == MetricUnit.Bytes) value / (1024.0 * 1024) else value, 1) to unit.label
        DisplayUnit.GiB -> if (native == MetricUnit.Bytes) format(value / (1024.0 * 1024 * 1024), 2) to unit.label
            else format(value / 1024, 1) to unit.label
        DisplayUnit.MiBPerSecond -> format(value / 1024, 1) to unit.label
        DisplayUnit.Percent -> (percentRange ?: sample.capacity?.takeIf { it > 0 }?.let { PlotRange(0.0, it) })
            ?.let { format(100 * it.fraction(value), 0) to unit.label } ?: ("—" to "")
        // Silence has no finite level: minus infinity, never a made-up floor.
        DisplayUnit.Dbfs -> (if (value > 0) format(percentDbfs(value), 1) else "−∞") to unit.label
    }
}
