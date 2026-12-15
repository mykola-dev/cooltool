package ds.cooltool.designsystem

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Overflow affordance independent of native overscroll, without a layer or input target. */
@Composable
fun Modifier.horizontalScrollEdgeShading(
    state: LazyListState,
    background: Color,
    width: Dp = 24.dp,
): Modifier = horizontalScrollEdgeShading(state.canScrollBackward, state.canScrollForward, background, width)

@Composable
fun Modifier.horizontalScrollEdgeShading(
    state: ScrollState,
    background: Color,
    width: Dp = 24.dp,
): Modifier = horizontalScrollEdgeShading(state.canScrollBackward, state.canScrollForward, background, width)

@Composable
private fun Modifier.horizontalScrollEdgeShading(
    backward: Boolean, forward: Boolean, background: Color, width: Dp,
): Modifier {
    val left by animateFloatAsState(if (backward) 1f else 0f, tween(180), label = "Left edge shade")
    val right by animateFloatAsState(if (forward) 1f else 0f, tween(180), label = "Right edge shade")
    return drawWithContent {
    drawContent()
    val fade = width.toPx().coerceAtMost(size.width / 2)
    if (fade <= 0f) return@drawWithContent
    if (left > 0f) {
        drawRect(
            Brush.horizontalGradient(listOf(background, background.copy(alpha = 0f)), 0f, fade),
            size = Size(fade, size.height), alpha = left,
        )
    }
    if (right > 0f) {
        val start = size.width - fade
        drawRect(
            Brush.horizontalGradient(listOf(background.copy(alpha = 0f), background), start, size.width),
            topLeft = Offset(start, 0f), size = Size(fade, size.height), alpha = right,
        )
    }
}
}
