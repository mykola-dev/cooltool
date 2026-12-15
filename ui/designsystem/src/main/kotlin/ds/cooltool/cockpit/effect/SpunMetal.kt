package ds.cooltool.cockpit.effect

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * "Spun Disc · Fine" from the FAB lab (assets/fab.html `.pb--spunfine`): a thin bevelled
 * rim, a flat face, two symmetric light wedges across the face (`.spun`, soft-light),
 * two narrow glints (`.shine`, screen) and fine concentric lathe rings (`.rings`, overlay).
 *
 * Everything is drawn as vector shaders at the final pixel size, so the rings are never
 * rasterised first and scaled afterwards. The ring period is snapped to whole device
 * pixels and each line is a ~1 px feathered peak (no hard stops) to keep it free of moiré.
 */

/** Colours of one disc state: the rim's vertical gradient and the face's radial one. */
@Immutable
data class SpunDiscColors(val rimTop: Color, val rimBottom: Color, val faceCenter: Color, val faceEdge: Color) {
    /** Multiplies RGB by [k] (press dimming). */
    fun dimmed(k: Float): SpunDiscColors =
        if (k == 1f) this else SpunDiscColors(rimTop.times(k), rimBottom.times(k), faceCenter.times(k), faceEdge.times(k))

    companion object {
        /** The mockup's `--hi/--mid/--lo` mapping for `.rim` and `.face`. */
        fun fromTones(hi: Color, mid: Color, lo: Color) = SpunDiscColors(
            rimTop = lerp(hi, Color.White, .3f),
            rimBottom = lo,
            faceCenter = lerp(mid, hi, .15f),
            faceEdge = lerp(mid, lo, .15f),
        )
    }
}

private fun Color.times(k: Float) = Color(red * k, green * k, blue * k, alpha)

/** Geometry and cached texture brushes for one disc size; build it in [CacheDrawScope]. */
class SpunDisc internal constructor(size: androidx.compose.ui.geometry.Size, onePx: Float, ringPeriod: Float, bevel: Float) {
    val center = Offset(size.width / 2, size.height / 2)
    val outer = size.minDimension / 2

    /** Face radius: the rim takes [bevel] of the box on each side. */
    val face = outer - size.minDimension * bevel

    /** The face as a clip path (for effects that must stay inside it, e.g. the bloom). */
    val faceClip = circle(center, face)

    // `inset 0 1px 0 rgba(255,255,255,.2)` and `inset 0 -1px 0 rgba(0,0,0,.35)` on the face.
    private val topLip = Path().apply { op(faceClip, circle(center + Offset(0f, onePx), face), PathOperation.Difference) }
    private val bottomLip = Path().apply { op(faceClip, circle(center - Offset(0f, onePx), face), PathOperation.Difference) }

    // CSS conic 0° is 12 o'clock; Compose sweep 0° is 3 o'clock, so the draw rotates by −90°.
    private val spun = Brush.sweepGradient(
        *spunStops(if (softLight) 1f else .38f, if (softLight) 1f else .45f),
        center = center,
    )
    private val shine = Brush.sweepGradient(
        0f to Color.Transparent,
        .100f to Color.White.copy(alpha = .35f), .122f to Color.White.copy(alpha = .35f),
        .222f to Color.Transparent, .556f to Color.Transparent,
        .600f to Color.White.copy(alpha = .35f), .622f to Color.White.copy(alpha = .35f),
        .722f to Color.Transparent, 1f to Color.Transparent,
        center = center,
    )

    // `repeating-radial-gradient(white .22 …, black .18 …, transparent …)`: one light and one
    // dark line per period, each about one device pixel wide with quarter-pixel feathering,
    // so the grain stays hairline-thin and anti-aliased instead of reading as broad bands.
    private val rings = run {
        fun at(px: Float) = (px / ringPeriod).coerceIn(0f, 1f)
        // Stronger than the mockup's .22/.18: on a ~450 dpi screen the thin lines need it.
        val light = Color.White.copy(alpha = .35f)
        val dark = Color.Black.copy(alpha = .28f)
        val core = .18f // half-width of the full-strength core, px
        val edge = .78f // half-width where the line has faded out, px
        val lightAt = 1f
        val darkAt = lightAt + ringPeriod / 2
        Brush.radialGradient(
            0f to Color.Transparent,
            at(lightAt - edge) to Color.Transparent, at(lightAt - core) to light,
            at(lightAt + core) to light, at(lightAt + edge) to Color.Transparent,
            at(darkAt - edge) to Color.Transparent, at(darkAt - core) to dark,
            at(darkAt + core) to dark, at(darkAt + edge) to Color.Transparent,
            1f to Color.Transparent,
            center = center, radius = ringPeriod, tileMode = TileMode.Repeated,
        )
    }

    /** Rim and face; [alpha] cross-fades a second state over the first. */
    fun DrawScope.drawSpunBase(colors: SpunDiscColors, alpha: Float = 1f) {
        drawCircle(
            Brush.verticalGradient(listOf(colors.rimTop, colors.rimBottom), center.y - outer, center.y + outer),
            outer, center, alpha,
        )
        // `radial-gradient(circle at 50% 50%, …)` sizes to the farthest corner of the face box.
        drawCircle(
            Brush.radialGradient(listOf(colors.faceCenter, colors.faceEdge), center, face * 1.4142f),
            face, center, alpha,
        )
    }

    /** Machined texture and the face lips; drawn once on top of every state. */
    fun DrawScope.drawSpunGrain() {
        rotate(-90f, center) {
            drawCircle(spun, face, center, blendMode = if (softLight) BlendMode.Softlight else BlendMode.SrcOver)
            drawCircle(shine, face, center, alpha = .55f, blendMode = BlendMode.Screen)
        }
        drawCircle(rings, face, center, alpha = .64f, blendMode = BlendMode.Overlay)
        drawPath(topLip, Color.White.copy(alpha = .2f))
        drawPath(bottomLip, Color.Black.copy(alpha = .35f))
    }

    private companion object {
        /** Soft-light needs API 29; older devices get a tamer source-over approximation. */
        val softLight = Build.VERSION.SDK_INT >= 29

        fun circle(c: Offset, r: Float) = Path().apply { addOval(Rect(c, r)) }

        fun spunStops(light: Float, dark: Float): Array<Pair<Float, Color>> {
            val base = Color.White.copy(alpha = .08f * light)
            val hot = Color.White.copy(alpha = .95f * light)
            val shade = Color.Black.copy(alpha = .55f * dark)
            return arrayOf(
                0f to base, 40f / 360 to hot, .25f to base, .375f to shade,
                .5f to base, 220f / 360 to hot, .75f to base, .875f to shade, 1f to base,
            )
        }
    }
}

/**
 * Builds the disc for the current size. [bevel] is the rim width as a fraction of the
 * box: the mockup's Fine is `.02`; the device-tuned default is 20 % thinner. The ring
 * period (1.7 dp, finer than the mockup's 2 px) is rounded to whole pixels, at least 4 px.
 */
fun CacheDrawScope.spunDisc(bevel: Float = .016f): SpunDisc =
    SpunDisc(size, 1.dp.toPx(), max(4, 1.7.dp.toPx().roundToInt()).toFloat(), bevel)
