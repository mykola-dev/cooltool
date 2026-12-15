package ds.cooltool.cockpit.icon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Default stroke of the Cockpit set; constant at every icon size (non-scaling stroke). */
val CockpitIconStroke = 1.5.dp

/**
 * Draws a [CockpitIcon] at [size]. The path scales with the box while the stroke
 * width stays [stroke], matching `vector-effect: non-scaling-stroke` in the mockup.
 * The glyph's drawn bounds are centred in the box, so asymmetric grid padding never
 * shifts it off the text or control it sits beside. [mirrorInRtl] flips directional
 * glyphs such as Back.
 */
@Composable
fun CtIcon(
    icon: CockpitIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
    stroke: Dp = CockpitIconStroke,
    mirrorInRtl: Boolean = icon == CockpitIcon.Back,
) {
    val px = with(LocalDensity.current) { size.toPx() }
    val path = remember(icon, px) { icon.fittedPath(px, 0f, fill = false) }
    val solid = remember(icon, px) { icon.fittedSolidPath(px, 0f, fill = false) }
    val rtl = mirrorInRtl && LocalLayoutDirection.current == LayoutDirection.Rtl
    val semantics = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else Modifier
    Canvas(modifier.size(size).then(semantics).then(if (rtl) Modifier.scale(-1f, 1f) else Modifier)) {
        if (icon.filled) drawPath(path, tint)
        else drawPath(path, tint, style = Stroke(stroke.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter))
        if (solid != null) drawPath(solid, tint)
    }
}
