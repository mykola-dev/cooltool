package ds.cooltool.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextMeasurer
import ds.cooltool.metrics.*


@Composable
internal fun gaugeCellWidth(appearance: PanelAppearance, metric: PanelMetric? = null): Dp = with(LocalDensity.current) {
    val preferred = (metric?.let(appearance::gaugeWidth) ?: appearance.globalGaugeWidth).dp
    preferred.roundToPx().coerceAtLeast(1).toDp()
}

internal val PanelAppearance.horizontalGauges: Boolean get() = gaugeOrientation == GaugeOrientation.Horizontal

/**
 * The gauge block's natural size in pixels. [stretchWidth]: Auto horizontal bars above or below
 * the labels take the panel's whole width; [width] is then their natural minimum.
 */
internal data class GaugeBlock(val width: Int, val minHeight: Int, val stretchWidth: Boolean = false)

@Composable
internal fun gaugeBlock(appearance: PanelAppearance, snapshot: State<PanelSnapshot>): GaugeBlock = with(LocalDensity.current) {
    val lines = appearance.rows(true)
    if (lines.isEmpty()) return GaugeBlock(0, 0)
    val measurer = rememberTextMeasurer()
    val spacing = appearance.gaugeSpacingDp.dp.roundToPx()
    fun gaps(count: Int) = spacing * (count - 1).coerceAtLeast(0)
    if (appearance.horizontalGauges) {
        val length = (appearance.gaugeLengthDp ?: AutoHorizontalGaugeLengthDp).dp.roundToPx()
        val width = lines.sumOf { horizontalCaptionPixels(appearance, snapshot, it, this, measurer) + length } + gaps(lines.size)
        val height = lines.maxOf { column -> column.sumOf { gaugeCellWidth(appearance, it).roundToPx() } + gaps(column.size) }
        return GaugeBlock(width, height, appearance.gaugeLengthDp == null && appearance.gaugePlacement.stacked)
    }
    // Widest row: each bar at its own width plus the spacing between bars.
    val width = lines.maxOf { row -> row.sumOf { gaugeCellWidth(appearance, it).roundToPx() } + gaps(row.size) }
    val caption = when (appearance.gaugeCaption) {
        GaugeCaption.None -> 0
        GaugeCaption.Text -> 7.sp.roundToPx()
        GaugeCaption.Icon -> gaugeIconSize(gaugeCellWidth(appearance)).roundToPx() + GaugeIconGap.roundToPx()
    }
    // Auto: stacked bars have no label height to borrow, so each keeps a readable minimum.
    val bar = (appearance.gaugeLengthDp?.dp ?: if (appearance.gaugePlacement.stacked) 24.dp else 10.dp).roundToPx()
    GaugeBlock(width, lines.size * (bar + caption) + gaps(lines.size))
}

/** Caption size: 7 sp, shrunk to the bar's width (vertical) or thickness (horizontal). */
private fun Density.gaugeCaptionSize(
    measurer: TextMeasurer, caption: String, barWidth: Dp, horizontal: Boolean, face: TextStyle,
): TextUnit {
    val limit = if (horizontal) 7.sp.toPx() else measurer.measure(caption,
        style = face.copy(fontSize = 7.sp)).size.width.coerceAtLeast(1).toFloat()
    return (7.sp.toPx() * minOf(1f, barWidth.toPx() / limit)).toSp()
}

private fun PanelAppearance.captionFont(): FontFamily =
    if (font == PanelFont.System) FontFamily.Monospace else font.family()

/** Caption face: the caption font with the panel's bold and italic choice. */
private fun PanelAppearance.captionFace(): TextStyle =
    TextStyle(fontFamily = captionFont(), fontWeight = panelFontWeight(null), fontStyle = panelFontStyle())

/** Bar thickness in pixels, matching [gaugeCellWidth] without composition. */
private fun Density.gaugeCellPixels(appearance: PanelAppearance, metric: PanelMetric): Int =
    appearance.gaugeWidth(metric).dp.roundToPx().coerceAtLeast(1)

/** Caption slot left of one column of horizontal bars, its gap to the bars included; 0 without captions. */
@Composable
fun horizontalCaptionPixels(
    appearance: PanelAppearance, snapshot: State<PanelSnapshot>, column: List<PanelMetric>,
    density: Density, measurer: TextMeasurer,
): Int = with(density) {
    val widest = column.maxOfOrNull { metric ->
        val barWidth = gaugeCellPixels(appearance, metric).toDp()
        when (appearance.gaugeCaption) {
            GaugeCaption.None -> 0
            GaugeCaption.Icon -> if (appearance.sensorIcon(metric) == null) 0 else gaugeIconSize(barWidth).roundToPx()
            GaugeCaption.Text -> {
                val method by remember(snapshot, metric) { snapshot.methodFor(metric) }
                val caption = appearance.shortLabel(metric, method)
                val face = appearance.captionFace()
                measurer.measure(caption, style = face.copy(fontSize = gaugeCaptionSize(measurer, caption, barWidth, true, face)),
                    softWrap = false, maxLines = 1).size.width
            }
        }
    } ?: 0
    if (widest == 0) 0 else widest + GaugeIconGap.roundToPx()
}

/** The chart lanes, left to right, each as wide as its weight, [PanelAppearance.chartGapDp] apart. */
@Composable
internal fun BackgroundChart(
    snapshot: State<PanelSnapshot>, spectrum: State<EqualizerFrame>, appearance: PanelAppearance, modifier: Modifier,
) {
    if (appearance.charts.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(appearance.chartGapDp.dp)) {
        appearance.charts.forEach { lane ->
            val color = Color(appearance.chartArgb(lane.source))
            val laneModifier = Modifier.weight(lane.weight.toFloat()).fillMaxHeight().clipToBounds()
            when (val source = lane.source) {
                // Off keeps the lane's place, empty, like a history lane without samples.
                ChartSource.Equalizer -> EqualizerChart(if (appearance.hasEqualizer) spectrum.value else EqualizerFrame(),
                    appearance.copy(chartBarWidthDp = appearance.chartBarWidth(source)), color, laneModifier)
                is ChartSource.History -> HistoryChart(snapshot,
                    appearance.copy(chartBarWidthDp = appearance.chartBarWidth(source)), source.metric, color, laneModifier)
            }
        }
    }
}

@Composable
private fun HistoryChart(
    snapshot: State<PanelSnapshot>, appearance: PanelAppearance, metric: PanelMetric, color: Color, modifier: Modifier,
) {
    val chartRange = remember(snapshot, metric, appearance) { snapshot.rangeFor(metric, appearance) }
    val chartHistory = remember(snapshot, metric) { snapshot.historyFor(metric) }
    val percent = appearance.displayUnits[metric] == DisplayUnit.Percent ||
        appearance.registry[metric].unit == MetricUnit.Percent
    val method by remember(snapshot, metric) { snapshot.methodFor(metric) }
    val words = readingWords()
    val description = stringResource(R.string.chart_description,
        method?.let(words::method) ?: words.title(metric, appearance.registry))
    Canvas(modifier.semantics { contentDescription = description }) {
        val range = chartRange.value ?: return@Canvas
        val history = chartHistory.value
        if (history.isEmpty()) return@Canvas
        val gradient = plotGradient(color, size.height)
        visibleHistorySticks(history, range, size.width, appearance.chartBarWidthDp.dp.toPx(), percent).forEach { stick ->
            val bar = stick.bar
            val x = stick.centerX
            drawLine(
                gradient,
                Offset(x, (1 - bar.baseline).toFloat() * size.height),
                Offset(x, (1 - bar.value).toFloat() * size.height),
                strokeWidth = stick.width,
            )
        }
        if (!percent && range.minimum < 0 && range.maximum > 0) {
            val y = (1 - range.fraction(0.0)).toFloat() * size.height
            drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}

/**
 * The gauge block fills the region it is given. Vertical: rows top to bottom; Auto bars share the
 * height, a fixed length sits at the bottom. Horizontal: stored rows are columns, left to right,
 * each a top-to-bottom stack of bars, the block centred vertically.
 */
@Composable
internal fun PanelGauges(snapshot: State<PanelSnapshot>, appearance: PanelAppearance, modifier: Modifier) {
    val spacing = appearance.gaugeSpacingDp.dp
    val fixed = appearance.gaugeLengthDp
    if (appearance.horizontalGauges) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val stretch = fixed == null && appearance.gaugePlacement.stacked
        val length = with(density) { (fixed ?: AutoHorizontalGaugeLengthDp).dp.roundToPx() }
        Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically) {
            appearance.rows(true).forEach { column ->
                val caption = horizontalCaptionPixels(appearance, snapshot, column, density, measurer)
                Column(if (stretch) Modifier.weight(1f) else Modifier.width(with(density) { (caption + length).toDp() }),
                    verticalArrangement = Arrangement.spacedBy(spacing)) {
                    column.forEach {
                        PanelGauge(snapshot, appearance, it, Modifier.fillMaxWidth(), stretch = true, horizontal = true,
                            captionWidth = with(density) { caption.toDp() })
                    }
                }
            }
        }
        return
    }
    Column(modifier.fillMaxSize(), verticalArrangement = if (fixed == null) Arrangement.spacedBy(spacing)
        else Arrangement.spacedBy(spacing, Alignment.Bottom)) {
        appearance.rows(true).forEach { row ->
            Row((if (fixed == null) Modifier.weight(1f) else Modifier).wrapContentWidth(Alignment.Start, unbounded = true),
                horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach {
                    PanelGauge(snapshot, appearance, it, if (fixed == null) Modifier.fillMaxHeight() else Modifier,
                        stretch = fixed == null)
                }
            }
        }
    }
}

/**
 * Shared native gauge drawing for the live overlay and enlarged layout editor. [stretch] fills the
 * given length, else the bar takes the fixed length (or legacy height). [horizontal] bars fill
 * left to right with the caption in a [captionWidth] slot on their left.
 */
@Composable
fun PanelGauge(
    snapshot: State<PanelSnapshot>, appearance: PanelAppearance, metric: PanelMetric,
    modifier: Modifier = Modifier,
    captionTopPadding: Dp = 0.dp,
    stretch: Boolean = false,
    horizontal: Boolean = false,
    captionWidth: Dp = 0.dp,
    /** Settings only: the bar's whole extent under the fill, so an empty bar still shows its bounds. */
    track: Color? = null,
) {
    val barWidth = gaugeCellWidth(appearance, metric)
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val words = readingWords()
    val sample = snapshot.panelReading(metric)
    val sensorColor = Color(appearance.sensorArgb(metric, sample))
    // Off: every caption (text or icon) uses the default sensor color; on: the bar's own color.
    val captionColor = if (appearance.colorGaugeCaptions) sensorColor
        else Color(appearance.palette.text ?: DefaultSensorArgb)
    val captionFont = appearance.captionFont()
    val captionShadow = LocalTextStyle.current.shadow?.let {
        it.copy(color = it.color.copy(alpha = it.color.alpha * captionColor.alpha))
    }
            val value = sample.plotValue()
            val range = remember(snapshot, metric, appearance) { snapshot.rangeFor(metric, appearance) }.value
            val color = sensorColor
            val magnitude = range != null && appearance.fillsFromZero(metric, range)
            val fillColor = color
            val fill = if (value != null && range != null) gaugeFillFraction(value, range, magnitude) else null
            // Dots mean "no data", whatever the state says: they appear only once the bar has had
            // nothing to show for [MissingGaugeGraceMillis]. Sources briefly report Waiting or
            // Unavailable while they start (Wi-Fi before its network callback, mobile before its
            // signal level), so opening the app or starting the panel never flashes them.
            val empty = fill == null
            var missing by remember(metric) { mutableStateOf(false) }
            LaunchedEffect(metric, empty) {
                missing = false
                if (empty) {
                    delay(MissingGaugeGraceMillis)
                    missing = true
                }
            }
            val full = sample.value?.let { formatSampleValue(metric, sample.copy(cpuShowRaw = false), words, appearance.registry) } ?: words.sampleState(sample.state)
            val caption = appearance.shortLabel(metric, sample.cpuMethod)
            val captionSize = density.gaugeCaptionSize(textMeasurer, caption, barWidth, horizontal, appearance.captionFace())
            val spokenText = stringResource(R.string.gauge_description,
                sample.cpuMethod?.let(words::method) ?: words.title(metric, appearance.registry), full,
                words.sampleState(if (sample.state.hasReading) SampleState.Ready else sample.state),
                range?.minimum?.let { formatReadingNumber(it, words.locale) } ?: "—",
                range?.maximum?.let { formatReadingNumber(it, words.locale) } ?: "—",
                appearance.registry[metric].unit.symbol.trim())
            val spoken = Modifier.semantics { contentDescription = spokenText }
            val length = (appearance.gaugeLengthDp ?: appearance.gaugeHeightDp).dp
            val captionStyle = TextStyle(
                fontWeight = appearance.panelFontWeight(null), fontStyle = appearance.panelFontStyle(),
                shadow = captionShadow,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            )
            if (horizontal) {
                Row(modifier.height(barWidth).then(spoken), verticalAlignment = Alignment.CenterVertically) {
                    if (captionWidth > 0.dp) {
                        Box(Modifier.width(captionWidth - GaugeIconGap).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                            if (appearance.gaugeCaption == GaugeCaption.Icon) appearance.sensorIcon(metric)?.let { icon ->
                                // Like the bars beside them, gauge icons take no text outline.
                                LabelIconPx(icon, captionColor, with(density) { gaugeIconSize(barWidth).toPx() },
                                    shadow = captionShadow)
                            }
                            if (appearance.gaugeCaption == GaugeCaption.Text) PanelOutlinedText(appearance) { layer, outline ->
                                Text(caption, layer, color = if (outline != null) appearance.textOutlineColor() else captionColor,
                                    fontSize = captionSize, lineHeight = captionSize, fontFamily = captionFont,
                                    maxLines = 1, softWrap = false, style = outline?.style(captionStyle) ?: captionStyle)
                            }
                        }
                        Spacer(Modifier.width(GaugeIconGap))
                    }
                    Canvas((if (stretch) Modifier.weight(1f) else Modifier.width(length)).fillMaxHeight()
                        .clip(RoundedCornerShape(appearance.cornerRadiusDp.dp))) {
                        track?.let { drawRect(it) }
                        if (value == null || range == null || fill == null) {
                            if (missing) drawMissingGauge(color, appearance.cornerRadiusDp.dp.toPx())
                        } else {
                            val width = fill.toFloat() * size.width
                            val radius = minOf(appearance.cornerRadiusDp.dp.toPx(), size.height / 2, width / 2)
                            drawRoundRect(horizontalPlotGradient(fillColor, size.width), Offset.Zero,
                                Size(width, size.height), CornerRadius(radius))
                        }
                    }
                }
                return
            }
            Column(modifier.width(barWidth).then(spoken)) {
                Canvas(Modifier.width(barWidth).align(Alignment.CenterHorizontally).then(
                    if (stretch) Modifier.weight(1f) else Modifier.height(length))
                    .clip(RoundedCornerShape(appearance.cornerRadiusDp.dp))) {
                    track?.let { drawRect(it) }
                    if (value == null || range == null || fill == null) {
                        if (missing) drawMissingGauge(color, appearance.cornerRadiusDp.dp.toPx())
                    } else {
                        val top = (1 - fill).toFloat() * size.height
                        val height = fill.toFloat() * size.height
                        // Round the fill itself: clipping the track only rounds a full bar's top.
                        val radius = minOf(appearance.cornerRadiusDp.dp.toPx(), size.width / 2, height / 2)
                        drawRoundRect(plotGradient(fillColor, size.height), Offset(0f, top), Size(size.width, height),
                            CornerRadius(radius))

                    }
                }
                if (appearance.gaugeCaption == GaugeCaption.Icon) appearance.sensorIcon(metric)?.let { icon ->
                    val px = with(density) { gaugeIconSize(barWidth).toPx() }
                    Box(Modifier.fillMaxWidth().padding(top = captionTopPadding + GaugeIconGap), contentAlignment = Alignment.Center) {
                        // Like the bars above them, gauge icons take no text outline.
                        LabelIconPx(icon, captionColor, px, shadow = captionShadow)
                    }
                }
                if (appearance.gaugeCaption == GaugeCaption.Text) PanelOutlinedText(appearance,
                    Modifier.fillMaxWidth().padding(top = captionTopPadding)) { layer, outline ->
                    Text(
                        caption, modifier = layer,
                        color = if (outline != null) appearance.textOutlineColor() else captionColor,
                        fontSize = captionSize, lineHeight = captionSize, fontFamily = captionFont,
                        textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                        style = outline?.style(captionStyle) ?: captionStyle,
                    )
                }
            }
}

/** Space between a bar and its icon caption, so the glyph never touches the bar. */
internal val GaugeIconGap = 2.dp

/** Icon caption edge: the bar width, at most 10 dp. */
internal fun gaugeIconSize(barWidth: Dp): Dp = minOf(barWidth, 10.dp)

/**
 * A gauge without a value to show (waiting, unavailable, no scale): the whole bar outlined by
 * round dots in the sensor color at [MissingGaugeAlpha] of its alpha, never a fill that could
 * read as a measurement. Dot size and spacing follow the bar's thickness (its shorter side).
 */
private fun DrawScope.drawMissingGauge(color: Color, cornerRadiusPx: Float) {
    val dots = missingGaugeDots(size.width, size.height, cornerRadiusPx, density) ?: return
    val inset = dots.diameter / 2
    val width = size.width - dots.diameter
    val height = size.height - dots.diameter
    val radius = (cornerRadiusPx - inset).coerceIn(0f, minOf(width, height) / 2)
    // A near-zero dash with a round cap draws a circle of the stroke's width at every step.
    drawRoundRect(color.copy(alpha = color.alpha * MissingGaugeAlpha), Offset(inset, inset), Size(width, height),
        CornerRadius(radius), style = Stroke(dots.diameter, cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(.01f, dots.step - .01f))))
}

/** How long a bar stays empty before it is drawn as missing; longer than any source's startup. */
internal const val MissingGaugeGraceMillis = 1_500L

/** Dot diameter and center distance for a missing gauge's outline, in px. */
internal data class MissingGaugeDots(val diameter: Float, val step: Float)

/**
 * Dots for a [width] × [height] px bar: diameter 1/16 and spacing 1/4 of its thickness, each kept
 * within readable bounds; the spacing is then evened out so a whole number of dots goes around.
 */
internal fun missingGaugeDots(width: Float, height: Float, cornerRadiusPx: Float, density: Float): MissingGaugeDots? {
    val thickness = minOf(width, height)
    val diameter = (thickness / 16).coerceIn(.75f * density, 1.25f * density)
    val w = width - diameter
    val h = height - diameter
    if (w <= 0f || h <= 0f) return null
    val radius = (cornerRadiusPx - diameter / 2).coerceIn(0f, minOf(w, h) / 2)
    val perimeter = 2 * (w + h) - (8 - 2 * Math.PI.toFloat()) * radius
    val target = (thickness / 4).coerceIn(2.5f * density, 5f * density)
    val count = maxOf(4, (perimeter / target).roundToInt())
    return MissingGaugeDots(diameter, perimeter / count)
}

/** Share of the sensor color's alpha kept by a missing gauge's dots. */
private const val MissingGaugeAlpha = .5f

/** Lightness only: never replace the selected alpha, including fully transparent colors. */
fun plotGradient(color: Color, height: Float): Brush = Brush.verticalGradient(
    plotGradientColors(color),
    startY = 0f, endY = height.coerceAtLeast(1f),
)

/** The vertical bar's lightness turned a quarter: light at the filled end (right), dark at the start. */
private fun horizontalPlotGradient(color: Color, width: Float): Brush = Brush.horizontalGradient(
    plotGradientColors(color).reversed(),
    startX = 0f, endX = width.coerceAtLeast(1f),
)

internal fun plotGradientColors(color: Color): List<Color> = listOf(
    lerp(color, Color.White.copy(alpha = color.alpha), .18f),
    lerp(color, Color.Black.copy(alpha = color.alpha), .18f),
)


@Composable
private fun EqualizerChart(frame: EqualizerFrame, appearance: PanelAppearance, color: Color, modifier: Modifier) {
    val width = with(LocalDensity.current) { appearance.chartBarWidthDp.dp.toPx().coerceAtLeast(1f) }
    var pixelWidth by remember { mutableIntStateOf(0) }
    val count = ((pixelWidth + 1) / (width + 1)).toInt().coerceIn(0, 512)
    val ready = frame.source == appearance.equalizerSource && frame.state == EqualizerState.Ready
    val target = remember(frame, count, appearance.equalizerMinimumHz,
        appearance.equalizerMaximumHz, appearance.equalizerSlopeTenthsDb, ready) {
        if (ready) spectrumBars(frame, count, appearance.equalizerMinimumHz,
            appearance.equalizerMaximumHz, appearance.equalizerSlopeTenthsDb) else emptyList()
    }
    // Do not carry peaks across source/capture/scale changes or missing audio sessions.
    val resetKey = listOf(frame.source, frame.sampleRateHz, frame.power.size, ready,
        appearance.equalizerFftSize, appearance.equalizerMinimumHz, appearance.equalizerMaximumHz,
        appearance.equalizerSlopeTenthsDb, count)
    val bars = decayedSpectrumBars(target, appearance.equalizerDecayMillis, resetKey)
    val spectrum = stringResource(R.string.equalizer_description)
    Canvas(modifier.onSizeChanged { pixelWidth = it.width }
        .semantics { contentDescription = spectrum }) {
        val heights = bars.value
        if (heights.isEmpty()) return@Canvas
        val gradient = plotGradient(color, size.height)
        heights.forEachIndexed { index, height ->
            val x = index * (width + 1) + width / 2
            if (height > 0f) drawLine(gradient,
                Offset(x, size.height), Offset(x, size.height * (1 - height)), strokeWidth = width)
        }
    }
}

/** Animate only a falling envelope; a settled spectrum does not keep a display-frame loop alive. */
@Composable
private fun decayedSpectrumBars(target: List<Float>, decayMillis: Int, resetKey: List<Any>): State<List<Float>> {
    if (decayMillis == 0) return rememberUpdatedState(target)
    val decay = remember(resetKey, decayMillis, target.size) { SpectrumDecay() }
    val shown = remember(decay) { mutableStateOf(target) }
    LaunchedEffect(decay, target) {
        if (target.isEmpty()) {
            shown.value = emptyList()
            return@LaunchedEffect
        }
        do {
            shown.value = decay.update(target, withFrameNanos { it }, decayMillis)
        } while (shown.value != target)
    }
    return shown
}

/** [PanelGauge] track in the settings previews: black at 20 %. */
val SettingsGaugeTrack = Color.Black.copy(alpha = .2f)
