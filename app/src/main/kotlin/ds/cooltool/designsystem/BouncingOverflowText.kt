package ds.cooltool.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** Draw-only, bidirectional marquee. The full text keeps its normal semantics. */
@Composable
fun BouncingOverflowText(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier, alignEnd: Boolean = false) =
    BouncingOverflowText(androidx.compose.ui.text.AnnotatedString(text), color, style, modifier, alignEnd = alignEnd)

@Composable
fun BouncingOverflowText(
    text: androidx.compose.ui.text.AnnotatedString, color: Color, style: TextStyle, modifier: Modifier = Modifier,
    inlineContent: Map<String, androidx.compose.foundation.text.InlineTextContent> = emptyMap(),
    /** Text that fits sits at the end (a value column); text that overflows still starts at the start. */
    alignEnd: Boolean = false,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var textPixels by remember { mutableIntStateOf(0) }
    var boxPixels by remember { mutableIntStateOf(0) }
    // A plain Box (not BoxWithConstraints), so the text can sit in rows that ask for intrinsic sizes.
    Box(modifier.fillMaxWidth().drawWithContent {
        clipRect { this@drawWithContent.drawContent() }
    }.onSizeChanged { boxPixels = it.width },
        contentAlignment = if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart) {
        val overflow = (textPixels - boxPixels).coerceAtLeast(0).toFloat()
        // Most catalog labels fit. Only overflowing text needs a layer or an animation job.
        val motion = if (overflow > 0f) {
            val offset = remember { Animatable(0f) }
            val latestOverflow by rememberUpdatedState(overflow)
            val speed = with(density) { 24.dp.toPx() }
            // Frequent value updates must not restart the pause or animation.
            LaunchedEffect(speed, rtl) {
                offset.snapTo(0f)
                if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
                while (true) {
                    delay(900)
                    val distance = latestOverflow
                    val duration = (distance / speed * 1_000).toInt().coerceAtLeast(300)
                    offset.animateTo(if (rtl) distance else -distance, tween(duration, easing = LinearEasing))
                    delay(900)
                    offset.animateTo(0f, tween(duration, easing = LinearEasing))
                }
            }
            Modifier.graphicsLayer {
                translationX = if (rtl) offset.value.coerceIn(0f, overflow)
                    else offset.value.coerceIn(-overflow, 0f)
            }
        } else Modifier
        Text(text, Modifier.wrapContentWidth(Alignment.Start, unbounded = true).then(motion),
            color = color, style = style, maxLines = 1, softWrap = false, inlineContent = inlineContent,
            onTextLayout = { textPixels = it.size.width })
    }
}
