package ds.cooltool.cockpit.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.Elevation
import ds.cooltool.cockpit.effect.elevationShadow
import ds.cooltool.cockpit.effect.topHighlight
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import kotlinx.coroutines.delay

/** One transient message. A new message replaces the visible one. */
data class CtToastData(
    val id: Long, val message: String, val icon: CockpitIcon,
    /** Optional single action (e.g. Undo); the toast then stays longer. */
    val action: String? = null, val onAction: (() -> Unit)? = null,
)

/** Holder for the single visible toast; call [show] from any event handler. */
@Stable
class CtToastState {
    var current: CtToastData? by mutableStateOf(null)
        private set
    private var serial = 0L

    fun show(message: String, icon: CockpitIcon = CockpitIcon.Check, action: String? = null, onAction: (() -> Unit)? = null) {
        current = CtToastData(++serial, message, icon, action, onAction)
    }

    fun dismiss(id: Long? = null) {
        if (id == null || current?.id == id) current = null
    }
}

@Composable
fun rememberCtToastState(): CtToastState = remember { CtToastState() }

/**
 * Cockpit toast (mockup `.toast`): surface-3 strip with an accent left rule, accent
 * icon and secondary text. Slides up from below with a light fade (280 ms) and back
 * down (200 ms); auto-dismisses after [durationMillis]. Announced politely.
 */
@Composable
fun CtToastHost(state: CtToastState, modifier: Modifier = Modifier, durationMillis: Long = 2600) {
    val motion = Cockpit.motion
    val data = state.current
    var shown by remember { mutableStateOf<CtToastData?>(null) }
    if (data != null) shown = data
    LaunchedEffect(data?.id) {
        val id = data?.id ?: return@LaunchedEffect
        delay(if (data.action != null) durationMillis * 2 else durationMillis)
        state.dismiss(id)
    }
    AnimatedVisibility(
        visible = data != null,
        modifier = modifier,
        // Slides up from below its own height with a light fade (maintainer request).
        enter = slideInVertically(motion.tween(280, CockpitMotion.EaseOut)) { it } +
            fadeIn(motion.tween(280, CockpitMotion.EaseOut), initialAlpha = .3f),
        exit = slideOutVertically(motion.tween(200, CockpitMotion.EaseIn)) { it } +
            fadeOut(motion.tween(200, CockpitMotion.EaseIn), targetAlpha = .3f),
    ) {
        shown?.let { toast ->
            CtToast(toast.message, toast.icon, action = toast.action?.let { label ->
                label to { toast.onAction?.invoke(); state.dismiss(toast.id) }
            })
        }
    }
}

/** The toast surface on its own (catalog, previews). */
@Composable
fun CtToast(
    message: String, icon: CockpitIcon = CockpitIcon.Check, modifier: Modifier = Modifier,
    action: Pair<String, () -> Unit>? = null,
) {
    val c = Cockpit.colors
    val shape = Cockpit.shapes.regular
    Row(
        modifier.fillMaxWidth()
            .elevationShadow(Elevation.E3, shape)
            .background(c.surface3, shape)
            .topHighlight(shape, .06f)
            .drawWithContent {
                drawContent()
                val px = 1.dp.toPx()
                drawRoundRect(c.lineStrong, Offset(px / 2, px / 2), Size(size.width - px, size.height - px),
                    androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(px))
                drawRect(c.accent, Offset.Zero, Size(3.dp.toPx(), size.height))
            }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 16.dp, end = if (action != null) 4.dp else 16.dp,
                top = if (action != null) 2.dp else 12.dp, bottom = if (action != null) 2.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CtIcon(icon, null, size = 20.dp, tint = c.accent)
        CtText(message, Cockpit.type.secondary, Modifier.weight(1f), color = c.fg)
        if (action != null) CtButton(action.first, action.second, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
    }
}
