package ds.cooltool.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ds.cooltool.metrics.DefaultTextOutlineArgb
import ds.cooltool.metrics.PanelAppearance

/** Bold replaces the face's own weight; otherwise [base] stays. */
fun PanelAppearance.panelFontWeight(base: FontWeight?): FontWeight? = if (fontBold) FontWeight.Bold else base

fun PanelAppearance.panelFontStyle(): FontStyle = if (fontItalic) FontStyle.Italic else FontStyle.Normal

/** Panel text weight and slant over [style]. */
fun TextStyle.withPanelFace(appearance: PanelAppearance): TextStyle =
    copy(fontWeight = appearance.panelFontWeight(fontWeight), fontStyle = appearance.panelFontStyle())

/** The outline under panel text (black by default), with its own alpha, independent of the text's. */
fun PanelAppearance.textOutlineColor(): Color = Color(textOutlineArgb ?: DefaultTextOutlineArgb)

/**
 * Text with the panel's outline: without one, [content] draws once on [modifier]. With one,
 * a stroked copy in the outline color (outline = true, hidden from accessibility) is drawn under the text.
 * The stroke is centred on the glyph edge, so its width is twice the outline.
 */
@Composable
fun PanelOutlinedText(
    appearance: PanelAppearance, modifier: Modifier = Modifier,
    content: @Composable (modifier: Modifier, outline: OutlineLayer?) -> Unit,
) {
    if (appearance.textOutlineDp <= 0f) return content(modifier, null)
    val px = with(LocalDensity.current) { appearance.textOutlineDp.dp.toPx() }
    Box(modifier, propagateMinConstraints = true) {
        content(Modifier.clearAndSetSemantics { }, OutlineLayer(px))
        content(Modifier, null)
    }
}

/** The outline copy's style: a round-joined stroke without the shadow. */
class OutlineLayer(val px: Float) {
    fun style(style: TextStyle): TextStyle =
        style.copy(drawStyle = Stroke(width = 2 * px, join = StrokeJoin.Round), shadow = null)
}

/**
 * Clips drawing to the bounds grown by the panel's outline width (on the end side too unless
 * [end] is false), so the outline of edge glyphs and icons is not cut. Layout is unchanged:
 * only drawing reaches into the neighbouring space. Without an outline it is [clipToBounds].
 */
fun Modifier.clipOutlineOutset(appearance: PanelAppearance, end: Boolean = true): Modifier =
    if (appearance.textOutlineDp <= 0f) clipToBounds() else drawWithContent {
        val outset = appearance.textOutlineDp.dp.toPx()
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        val endOutset = if (end) outset else 0f
        clipRect(
            left = -(if (rtl) endOutset else outset), top = -outset,
            right = size.width + (if (rtl) outset else endOutset), bottom = size.height + outset,
        ) { this@drawWithContent.drawContent() }
    }
