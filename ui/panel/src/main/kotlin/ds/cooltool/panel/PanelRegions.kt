package ds.cooltool.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import ds.cooltool.metrics.*

/** Place the entire text block once. Its labels, rows and columns are untouched.
 * Gauges keep their own block on one side of the labels: left or right (the remaining width
 * holds the labels), or above or below them ([GaugePlacement.stacked]: the gauges then take the
 * panel's extra height). The background chart fills the label region only, never the gauges.
 * Measure all regions in one pass so placement uses the real panel size.
 */
@Composable
internal fun PanelRegions(
    appearance: PanelAppearance,
    block: GaugeBlock,
    emptyHeightPx: Int,
    gauges: @Composable () -> Unit,
    labels: @Composable () -> Unit,
    chart: @Composable () -> Unit = {},
) {
    Layout(content = {
        Box { gauges() }
        Box(if (appearance.visibleMetrics.isEmpty()) Modifier else Modifier.padding(
            horizontal = appearance.textBlockPaddingDp.dp, vertical = appearance.textBlockVerticalPaddingDp.dp,
        )) { labels() }
        Box { chart() }
    }) { measurables, constraints ->
        val placement = appearance.gaugePlacement
        val stacked = placement.stacked
        val hasGauges = appearance.gauges.isNotEmpty()
        val side = if (stacked || !hasGauges) 0 else block.width
        val remaining = (constraints.maxWidth - side).coerceAtLeast(0)
        val label = measurables[1].measure(constraints.copy(
            minWidth = 0, maxWidth = remaining, minHeight = 0,
        ))
        val empty = !hasGauges && appearance.visibleMetrics.isEmpty()
        val labelHeight = if (appearance.visibleMetrics.isEmpty()) 0 else label.height
        val gaugeMinimum = if (hasGauges) block.minHeight else 0
        val natural = if (stacked) gaugeMinimum + labelHeight else maxOf(gaugeMinimum, label.height)
        val height = constraints.constrainHeight(panelDimension(
            appearance.minimumHeightDp.dp.roundToPx(),
            if (empty) emptyHeightPx else natural, 1, constraints.maxHeight))
        val gaugeHeight = if (!hasGauges) 0 else if (stacked) (height - labelHeight).coerceAtLeast(0) else height
        val gaugeWidth = when {
            !hasGauges -> 0
            stacked && block.stretchWidth -> constraints.maxWidth
            else -> block.width.coerceAtMost(constraints.maxWidth)
        }
        val gauge = measurables[0].measure(Constraints.fixed(gaugeWidth, gaugeHeight))
        val labelX = if (placement == GaugePlacement.Left) side else 0
        val labelY = if (placement == GaugePlacement.Top) gaugeHeight else 0
        val chartX = labelX
        val chartY = labelY
        val chartBox = measurables[2].measure(Constraints.fixed(
            (constraints.maxWidth - side).coerceAtLeast(0), (height - if (stacked) gaugeHeight else 0).coerceAtLeast(0)))
        layout(constraints.maxWidth, height) {
            chartBox.place(chartX, chartY)
            when (placement) {
                GaugePlacement.Left, GaugePlacement.Top -> gauge.place(0, 0)
                GaugePlacement.Right -> gauge.place(constraints.maxWidth - gauge.width, 0)
                GaugePlacement.Bottom -> gauge.place(0, height - gauge.height)
            }
            if (stacked) label.place(
                labelHorizontalOffset(LabelHorizontalAlignment.Left, remaining, label.width), labelY,
            ) else label.place(
                labelX + labelHorizontalOffset(LabelHorizontalAlignment.Left, remaining, label.width),
                labelVerticalOffset(LabelVerticalAlignment.Center, height, label.height),
            )
        }
    }
}
