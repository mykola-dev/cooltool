package ds.cooltool.cockpit.component

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import kotlinx.coroutines.delay

/**
 * A short, non-focusable label above its anchor (below when there is no room), shown on
 * long press of an icon-only control. It dismisses itself after [durationMillis].
 * Place it inside the anchor's layout so the popup attaches to the anchor's bounds.
 */
@Composable
fun CtTooltip(text: String, visible: Boolean, dismiss: () -> Unit, durationMillis: Long = 1500) {
    if (!visible) return
    LaunchedEffect(text) { delay(durationMillis); dismiss() }
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val state = remember { MutableTransitionState(false) }.apply { targetState = true }
    val transition = rememberTransition(state, label = "tooltip")
    val alpha by transition.animateFloat({ motion.medium() }, label = "tooltip alpha") { if (it) 1f else 0f }
    Popup(
        popupPositionProvider = remember(gap) { AboveAnchor(gap) },
        onDismissRequest = dismiss,
        properties = PopupProperties(focusable = false),
    ) {
        CtText(text, Cockpit.type.label,
            Modifier.graphicsLayer { this.alpha = alpha }
                .background(c.surface3, Cockpit.shapes.regular)
                .border(1.dp, c.lineStrong, Cockpit.shapes.regular)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            color = c.fg, maxLines = 1)
    }
}

private class AboveAnchor(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - gap - popupContentSize.height
        val y = if (above >= 0) above else anchorBounds.bottom + gap
        return IntOffset(x, y)
    }
}
