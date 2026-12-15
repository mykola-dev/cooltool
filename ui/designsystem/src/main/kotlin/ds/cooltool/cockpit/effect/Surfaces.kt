package ds.cooltool.cockpit.effect

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitShapes

/** Elevation levels of the mockup (`--elev-1…3`): inner top highlight plus a drop shadow. */
enum class Elevation { E1, E2, E3 }

/** Drop shadow of [level] without the inner highlight; place before the background. */
fun Modifier.elevationShadow(level: Elevation, shape: Shape): Modifier = when (level) {
    Elevation.E1 -> dropShadow(shape, Shadow(6.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .6f))
    Elevation.E2 -> dropShadow(shape, Shadow(18.dp, Color.Black, spread = (-6).dp, offset = DpOffset(0.dp, 8.dp), alpha = .8f))
    Elevation.E3 -> dropShadow(shape, Shadow(36.dp, Color.Black, spread = (-10).dp, offset = DpOffset(0.dp, 18.dp), alpha = .9f))
}

/** The 1 dp inner top highlight shared by every raised surface; place after the background. */
fun Modifier.topHighlight(shape: Shape, alpha: Float = .05f): Modifier =
    innerShadow(shape, Shadow(0.dp, Color.White, offset = DpOffset(0.dp, 1.dp), alpha = alpha))

/** Raised surface: shadow, fill, inner highlight. */
fun Modifier.raised(level: Elevation, shape: Shape, fill: Brush): Modifier =
    elevationShadow(level, shape).background(fill, shape).topHighlight(shape, if (level == Elevation.E3) .06f else .05f)

/** Card fill: vertical card gradient, e2 elevation and a 1 dp line ring. */
@Composable
fun Modifier.cardSurface(shape: Shape = CockpitShapes.large, level: Elevation = Elevation.E2): Modifier {
    val c = Cockpit.colors
    return raised(level, shape, Brush.verticalGradient(listOf(c.cardTop, c.cardBottom))).border(1.dp, c.line, shape)
}

/** Recessed well (switch tracks, wheel bodies, segmented tracks). */
@Composable
fun Modifier.well(shape: Shape, ring: Color = Cockpit.colors.lineStrong, fill: Color = Cockpit.colors.well): Modifier =
    background(fill, shape)
        .innerShadow(shape, Shadow(4.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .5f))
        .border(1.dp, ring, shape)

/** Cockpit corner brackets: short accent L-marks at the top-left and bottom-right corners. */
fun Modifier.cornerBrackets(color: Color, length: Dp = 12.dp, stroke: Dp = 1.dp): Modifier = drawWithContent {
    drawContent()
    val l = length.toPx()
    val s = stroke.toPx()
    drawRect(color, Offset.Zero, Size(l, s))
    drawRect(color, Offset.Zero, Size(s, l))
    drawRect(color, Offset(size.width - l, size.height - s), Size(l, s))
    drawRect(color, Offset(size.width - s, size.height - l), Size(s, l))
}

/** Alpha checkerboard drawn behind translucent color samples. */
fun Modifier.checkerboard(dark: Color, light: Color, cell: Dp = 6.dp, shape: Shape = RectangleShape): Modifier =
    drawBehind {
        val c = cell.toPx()
        clipRect {
            drawRect(light)
            var y = 0
            while (y * c < size.height) {
                var x = y % 2
                while (x * c < size.width) {
                    drawRect(dark, Offset(x * c, y * c), Size(c, c))
                    x += 2
                }
                y++
            }
        }
    }
