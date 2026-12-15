package ds.cooltool.cockpit.effect

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

/*
 * The convex "lens" recipe shared by the joystick handle and the Power button
 * (mockup `.joy-handle .lens/.gloss`, `.fab .lens/.sheen/.gloss`).
 */

/** `radial-gradient(circle at 50% 36%, [stops])` sized to the farthest corner, as a disk. */
fun DrawScope.drawLens(inner: Color, middle: Color, outer: Color, alpha: Float = 1f) {
    val center = Offset(size.width / 2, size.height * .36f)
    val farthest = hypot(size.width / 2, size.height - center.y)
    drawCircle(Brush.radialGradient(0f to inner, .52f to middle, 1f to outer, center = center, radius = farthest), alpha = alpha)
}

/**
 * Glossy cap: an egg-shaped highlight over the top 46 % (`border-radius: 50% 50% 46% 46% /
 * 64% 64% 36% 36%`) filled with `radial-gradient(ellipse 72% 64% at 50% 6%, …)`.
 */
fun DrawScope.drawGlossCap(inset: Dp = 9.dp, top: Dp = 2.dp, strength: Float = .62f) {
    val left = inset.toPx()
    val y = top.toPx()
    val w = size.width - left * 2
    val h = size.height * .46f
    val cap = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(left, y, left + w, y + h),
                topLeft = CornerRadius(w * .5f, h * .64f), topRight = CornerRadius(w * .5f, h * .64f),
                bottomRight = CornerRadius(w * .46f, h * .36f), bottomLeft = CornerRadius(w * .46f, h * .36f),
            ),
        )
    }
    val focus = Offset(left + w / 2, y + h * .06f)
    val rx = w * .72f
    val ry = h * .64f
    clipPath(cap) {
        withTransform({ scale(1f, ry / rx, pivot = focus) }) {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = strength), .52f to Color.White.copy(alpha = .16f), .78f to Color.Transparent,
                    center = focus, radius = rx,
                ),
                radius = rx * 2, center = focus,
            )
        }
    }
}

/**
 * Rotating-light sheen of the Power lens: `conic-gradient(from 200deg, transparent 0 20%,
 * white·12 % 28 %, transparent 36 % 70 %, white·6 % 78 %, transparent 86 %)`.
 */
fun DrawScope.drawSheen() {
    // CSS conic 0° is 12 o'clock; Compose sweep 0° is 3 o'clock → rotate by 200 − 90.
    rotate(110f) {
        drawCircle(
            Brush.sweepGradient(
                0f to Color.Transparent, .20f to Color.Transparent,
                .28f to Color.White.copy(alpha = .12f),
                .36f to Color.Transparent, .70f to Color.Transparent,
                .78f to Color.White.copy(alpha = .06f),
                .86f to Color.Transparent, 1f to Color.Transparent,
                center = center,
            ),
        )
    }
}
