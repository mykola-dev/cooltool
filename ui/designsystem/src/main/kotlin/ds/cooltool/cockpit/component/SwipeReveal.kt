package ds.cooltool.cockpit.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One action revealed under a swiped row: an icon over a short condensed caption. */
data class CtSwipeAction(val label: String, val icon: CockpitIcon, val onClick: () -> Unit, val critical: Boolean = false)

/** Width of one revealed action. */
private val SwipeActionWidth = 84.dp

/**
 * A row that slides right to reveal [actions] underneath it, at its start. A rightward swipe opens
 * it, a leftward one (or a tap on the row) closes it; other gestures (vertical scroll, a pager's
 * leftward swipe, a long press) pass through. Choosing an action closes the row. [open] is
 * hoisted so a list keeps at most one row open. The actions are hidden from accessibility while
 * closed: callers offer the same actions as custom accessibility actions.
 */
@Composable
fun CtSwipeReveal(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    actions: List<CtSwipeAction>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val c = Cockpit.colors
    val density = LocalDensity.current
    val revealPx = with(density) { (SwipeActionWidth * actions.size).toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val latestOpen = rememberUpdatedState(onOpenChange)
    val isOpen = rememberUpdatedState(open)
    val motion = Cockpit.motion
    LaunchedEffect(open, revealPx) { offset.animateTo(if (open) revealPx else 0f, motion.medium()) }
    Box(modifier.clipToBounds()) {
        Row(Modifier.matchParentSize().then(if (open) Modifier else Modifier.clearAndSetSemantics { }),
            horizontalArrangement = Arrangement.Start) {
            // Mirrored: the first action sits next to the row, the last (Delete) at the outer edge.
            actions.asReversed().forEach { action ->
                val tint = if (action.critical) c.critical else c.fg
                Column(
                    Modifier.width(SwipeActionWidth).fillMaxHeight()
                        .background(if (action.critical) c.critical.copy(alpha = .14f) else c.surface3)
                        .clickable(enabled = enabled && open, role = Role.Button) {
                            latestOpen.value(false)
                            action.onClick()
                        }
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CtIcon(action.icon, null, size = 22.dp, tint = tint)
                    // The ordinary secondary face in sentence case, a size smaller.
                    CtText(action.label, Cockpit.type.secondary.let { it.copy(style = it.style.copy(fontSize = 12.sp)) }, color = tint, maxLines = 1,
                        textAlign = TextAlign.Center)
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(c.bg)
                .pointerInput(enabled, revealPx) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var over = 0f
                        // A closed row only takes rightward swipes, so a pager still gets leftward ones.
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            if (offset.value > 0f || overSlop > 0f) { over = overSlop; change.consume() }
                        } ?: return@awaitEachGesture
                        var x = (offset.value + over).coerceIn(0f, revealPx)
                        scope.launch { offset.snapTo(x) }
                        val ended = horizontalDrag(drag.id) { change ->
                            x = (x + change.positionChange().x).coerceIn(0f, revealPx)
                            scope.launch { offset.snapTo(x) }
                            change.consume()
                        }
                        val opened = ended && x > revealPx / 2 || !ended && isOpen.value
                        scope.launch { offset.animateTo(if (opened) revealPx else 0f, motion.medium()) }
                        if (opened != isOpen.value) latestOpen.value(opened)
                    }
                },
        ) {
            content()
            // While open, a tap anywhere on the row closes it instead of acting on the row.
            if (open) Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null) {
                latestOpen.value(false)
            })
        }
    }
}
