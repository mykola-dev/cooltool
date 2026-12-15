package ds.cooltool.panel

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.metrics.*

/** Explicit background, else the default semi-transparent black. */
fun PanelAppearance.backgroundArgb(): Long = palette.background ?: DefaultBackgroundArgb

@Composable
fun LivePanel(
    snapshot: State<PanelSnapshot>,
    spectrum: State<EqualizerFrame>,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    appearance: PanelAppearance = PanelAppearance(),
    availableWidthPx: Int? = null,
    statusBarHeightPx: Int? = null,
    onWidthRequest: (Int) -> Unit = {},
) {
    // A disabled sensor keeps its slot and reads as "—" (never "…" waiting, never a zero).
    val shown = remember(snapshot, appearance.disabledMetrics) { snapshot.withDisabledRows(appearance.disabledMetrics) }
    LivePanelContent(shown, spectrum, modifier, compact, appearance.activePresentation(), availableWidthPx, statusBarHeightPx, onWidthRequest)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LivePanelContent(
    snapshot: State<PanelSnapshot>, spectrum: State<EqualizerFrame>,
    modifier: Modifier, compact: Boolean, appearance: PanelAppearance,
    availableWidthPx: Int?, statusBarHeightPx: Int?, onWidthRequest: (Int) -> Unit,
) {
    val background = appearance.backgroundArgb()
    val textShadow = if ((background shr 24) < 255) {
        Shadow(
            color = MaterialTheme.colorScheme.inverseSurface,
            blurRadius = with(LocalDensity.current) { 1.dp.toPx() },
        )
    } else null
    Surface(
        modifier = modifier.alpha(appearance.opacityPercent / 100f),
        shape = RectangleShape,
        color = Color(background),
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        BoxWithConstraints {
            val density = LocalDensity.current
            val style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = appearance.font.family(),
                fontWeight = if (appearance.font == PanelFont.System) MaterialTheme.typography.labelMedium.fontWeight
                    else androidx.compose.ui.text.font.FontWeight.Normal,
                fontSize = appearance.textSp.sp,
                lineHeight = (appearance.textSp + 2).sp,
                shadow = textShadow,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.LastLineBottom,
                ),
            ).withPanelFace(appearance)
            val block = gaugeBlock(appearance, snapshot)
            val empty = appearance.gauges.isEmpty() && appearance.visibleMetrics.isEmpty()
            val emptyHeight = with(density) {
                statusBarHeightPx?.takeIf { it > 0 }
                    ?: WindowInsets.statusBarsIgnoringVisibility.getTop(this).takeIf { it > 0 } ?: 24.dp.roundToPx()
            }
            val gaugePixels = block.width
            // The grid's cells, never overflowing text, so a long label cannot widen the panel.
            val textPixels = appearance.rows(false).maxOfOrNull { row ->
                (0 until appearance.labelRowCells(row)).sumOf { with(density) { appearance.labelColumnWidth(it).dp.roundToPx() } }
            }?.plus(with(density) { (2 * appearance.textBlockPaddingDp).dp.roundToPx() }) ?: 0
            val available = availableWidthPx ?: constraints.maxWidth
            // Gauges above or below share the width with the labels instead of adding to it.
            val contentPixels = if (appearance.gaugePlacement.stacked) maxOf(gaugePixels, textPixels)
                else gaugePixels + textPixels
            val requestedWidth = panelDimension(
                with(density) { appearance.widthDp.dp.roundToPx() },
                if (empty) emptyHeight * 3 else contentPixels,
                1,
                available,
            ).coerceAtLeast(1)
            SideEffect {
                onWidthRequest(requestedWidth)
            }
            val widthPixels = requestedWidth.coerceAtMost(constraints.maxWidth)
            val panelWidth = with(density) { widthPixels.toDp() }
            Box(Modifier.width(panelWidth).clipToBounds()) {
                ProvideTextStyle(style) {
                    PanelRegions(appearance, block, emptyHeightPx = emptyHeight, gauges = {
                        if (appearance.gauges.isNotEmpty()) {
                            PanelGauges(snapshot, appearance, Modifier)
                        }
                    }, labels = { CatalogRows(snapshot, appearance, compact) },
                        chart = { BackgroundChart(snapshot, spectrum, appearance, Modifier.fillMaxSize().clipToBounds()) })
                }
            }
        }
    }
}
