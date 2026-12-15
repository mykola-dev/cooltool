package ds.cooltool.cockpit.theme

import android.content.res.Configuration
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.bringIntoView
import kotlinx.coroutines.launch

/** TV form factor, independent of screen size or whether a keyboard happens to be attached. */
val isTelevision: Boolean
    @Composable @ReadOnlyComposable get() =
        LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

/**
 * Makes this a focus group that focus re-enters at its last focused child, or at
 * [fallback] (e.g. the selected tab) the first time, instead of the nearest child.
 * Next/Previous do not enter it, which bounds [rowWiseVerticalFocus] at the page edge.
 */
fun Modifier.focusEntersAt(fallback: FocusRequester?): Modifier =
    focusProperties {
        onEnter = {
            if (requestedFocusDirection == FocusDirection.Next || requestedFocusDirection == FocusDirection.Previous) {
                cancelFocusChange()
            }
        }
    }.focusGroup().focusRestorer(fallback ?: FocusRequester.Default).focusGroup()

/**
 * On TV, makes a scroll viewport (placed before its `verticalScroll(state)`) a focus stop
 * whose Up/Down scroll [state] in steps, for text that has nothing focusable to move
 * through. Down from a control inside also scrolls on while there is more. At either end
 * the arrows move focus as usual; Up at the top moves to the first control inside.
 */
@Composable
fun Modifier.remoteScrollArea(state: androidx.compose.foundation.ScrollState): Modifier {
    if (!isTelevision) return this
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val self = androidx.compose.runtime.remember { FocusRequester() }
    // [0]: the stop itself is focused; [1]: it or a control inside is.
    val selfFocused = androidx.compose.runtime.remember { booleanArrayOf(false, false) }
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { RemoteScrollStep.toPx() }
    fun scroll(by: Float) = scope.launch { state.animateScrollBy(by) }
    // The focus ring sits outside the content: the stop grows by the gap on every side and
    // insets its viewport by as much, so the text stays where it was.
    return layout { measurable, constraints ->
        val h = RemoteScrollGap.x.roundToPx()
        val v = RemoteScrollGap.y.roundToPx()
        val placeable = measurable.measure(constraints.offset(2 * h, 2 * v))
        layout(placeable.width - 2 * h, placeable.height - 2 * v) { placeable.place(-h, -v) }
    }.focusRequester(self)
        .onFocusChanged { selfFocused[0] = it.isFocused; selfFocused[1] = it.hasFocus }
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionDown -> state.canScrollForward.also {
                    if (it) {
                        if (!selfFocused[0]) self.requestFocus()
                        scroll(step)
                    }
                }
                Key.DirectionUp -> when {
                    !selfFocused[0] -> false
                    state.canScrollBackward -> true.also { scroll(-step) }
                    // Next from the stop is its first control inside, if it has one.
                    else -> focusManager.moveFocus(FocusDirection.Next).also { moved ->
                        if (moved && !selfFocused[1]) focusManager.moveFocus(FocusDirection.Previous)
                    }
                }
                else -> false
            }
        }
        .indication(interaction, rememberCtIndication(CockpitShapes.regular))
        .focusable(interactionSource = interaction)
        .padding(horizontal = RemoteScrollGap.x, vertical = RemoteScrollGap.y)
}

private val RemoteScrollStep = 120.dp
private val RemoteScrollGap = androidx.compose.ui.unit.DpOffset(8.dp, 6.dp)

/**
 * Within this container (a settings page), remote arrows follow reading order:
 * Up/Down always reach the adjacent row (found in Next/Previous order), so controls at
 * the right edge are never skipped by the geometric search, and land on its control
 * horizontally closest to the current one (same column in a grid).
 * Left/Right move within the current row only and stop at its ends, instead of jumping
 * to a far control (and scrolling the page there). Controls that use arrows themselves
 * (rulers, joystick) consume them first. Past the container's first or last row (tabs,
 * bars), the platform's geometric search applies for Up/Down, since Next/Previous order
 * across window slots is not reading order.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.rowWiseVerticalFocus(): Modifier {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val focused = androidx.compose.runtime.remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
    val slack = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val gate = androidx.compose.runtime.remember { HopGate() }
    val context = with(androidx.compose.ui.platform.LocalDensity.current) { RevealAbove.toPx() to RevealBelow.toPx() }
    gate.above = context.first
    gate.below = context.second
    // No focus group here: geometric search scores a group by its bounds, and a scrolled
    // page's bounds reach below the bottom bar, which would hide the page from Up.
    return then(HopGateElement(gate)).onFocusedBoundsChanged { coordinates ->
        gate.focused = coordinates?.takeIf { it.isAttached }
        focused[0] = gate.focused?.boundsInRoot()
    }.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.key !in Arrows) return@onKeyEvent false
        gate.hop { rowKey(event.key, focusManager, focused, slack, rtl) }
    }
}

/**
 * One arrow press for [rowWiseVerticalFocus]. Returns whether it was handled here; false
 * leaves the press to the platform's geometric search.
 */
private fun rowKey(
    key: Key,
    focusManager: androidx.compose.ui.focus.FocusManager,
    focused: Array<androidx.compose.ui.geometry.Rect?>,
    slack: Float,
    rtl: Boolean,
): Boolean {
    val start = focused[0] ?: return false
    val forward = when (key) {
        Key.DirectionRight -> !rtl
        Key.DirectionLeft -> rtl
        else -> null
    }
    if (forward != null) {
        // One reading-order step, kept only while it stays on this row.
        val before = focused[0]
        val moved = focusManager.moveFocus(if (forward) FocusDirection.Next else FocusDirection.Previous)
        val now = focused[0]
        if (!moved && now == before) return true
        val sameRow = now != null && now != start &&
            now.top < start.bottom - slack && now.bottom > start.top + slack
        if (!sameRow) focusManager.moveFocus(if (forward) FocusDirection.Previous else FocusDirection.Next)
        return true
    }
    val down = when (key) {
        Key.DirectionDown -> true
        Key.DirectionUp -> false
        else -> return false
    }
    val step = if (down) FocusDirection.Next else FocusDirection.Previous
    var hops = 0
    while (hops < MaxRowHops) {
        val before = focused[0]
        val moved = focusManager.moveFocus(step)
        val now = focused[0]
        if (!moved && now == before) break
        hops++
        // Null: focus left this container, where Next/Previous order is not reading order.
        if (now == null || now == start) break
        val wrapped = if (down) now.top < start.top - slack else now.bottom > start.bottom + slack
        if (wrapped) break
        val otherRow = if (down) now.top >= start.bottom - slack else now.bottom <= start.top + slack
        if (otherRow) {
            settleInRow(focusManager, focused, start, now, step, slack)
            return true
        }
    }
    val back = if (down) FocusDirection.Previous else FocusDirection.Next
    repeat(hops) { focusManager.moveFocus(back) }
    return false
}

/**
 * Focus is on the first control reached in the adjacent row ([row]); walk on through that
 * row and come back to its control horizontally closest to [start].
 */
private fun settleInRow(
    focusManager: androidx.compose.ui.focus.FocusManager,
    focused: Array<androidx.compose.ui.geometry.Rect?>,
    start: androidx.compose.ui.geometry.Rect,
    row: androidx.compose.ui.geometry.Rect,
    step: FocusDirection,
    slack: Float,
) {
    fun distance(rect: androidx.compose.ui.geometry.Rect) = kotlin.math.abs(rect.center.x - start.center.x)
    var best = 0
    var bestDistance = distance(row)
    var hops = 0
    while (hops < MaxRowHops) {
        val before = focused[0]
        val moved = focusManager.moveFocus(step)
        val now = focused[0]
        if (!moved && now == before) break
        hops++
        if (now == null || now.top >= row.bottom - slack || now.bottom <= row.top + slack) break
        val d = distance(now)
        if (d < bestDistance) { bestDistance = d; best = hops }
    }
    val back = if (step == FocusDirection.Next) FocusDirection.Previous else FocusDirection.Next
    repeat(hops - best) { focusManager.moveFocus(back) }
}

private const val MaxRowHops = 64

private val Arrows = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/** Context kept visible around a control revealed by row navigation: its title above, the next row below. */
private val RevealAbove = 56.dp
private val RevealBelow = 40.dp

/**
 * Row navigation peeks at neighbouring controls by moving focus there and back. Each focus
 * change asks the scroll container to reveal that control; those requests are dispatched
 * after the hop, and one for a control that is already visible returns at once without
 * cancelling earlier ones, so a peek could scroll the page away from where focus settles.
 * The gate drops every reveal request made until the frame after a [hop], then reveals
 * the settled control with some context around it.
 */
private class HopGate {
    var hopping = false
    /** Hops whose queued requests have not all run yet. */
    var draining = 0
    var focused: androidx.compose.ui.layout.LayoutCoordinates? = null
    var node: HopGateNode? = null
    var above = 0f
    var below = 0f

    inline fun hop(block: () -> Boolean): Boolean {
        val handled = try {
            hopping = true
            block()
        } finally {
            hopping = false
        }
        node?.settle()
        return handled
    }
}

private class HopGateElement(val gate: HopGate) : androidx.compose.ui.node.ModifierNodeElement<HopGateNode>() {
    override fun create() = HopGateNode(gate)
    override fun update(node: HopGateNode) { node.setGate(gate) }
    override fun equals(other: Any?) = other is HopGateElement && other.gate === gate
    override fun hashCode() = gate.hashCode()
}

private class HopGateNode(private var gate: HopGate) : Modifier.Node(),
    androidx.compose.ui.relocation.BringIntoViewModifierNode {
    fun setGate(value: HopGate) {
        if (gate.node === this) gate.node = null
        gate = value
        if (isAttached) gate.node = this
    }

    override fun onAttach() { gate.node = this }
    override fun onDetach() {
        if (gate.node === this) gate.node = null
        gate.draining = 0
    }

    override suspend fun bringIntoView(
        childCoordinates: androidx.compose.ui.layout.LayoutCoordinates,
        boundsProvider: () -> androidx.compose.ui.geometry.Rect?,
    ) {
        if (gate.hopping || gate.draining > 0) return
        forward(childCoordinates, boundsProvider)
    }

    /**
     * Ends the drain after the hop's queued requests, then reveals the control focused by
     * then (also when the press fell through to the platform's search), if it is in here.
     */
    fun settle() {
        if (!isAttached) return
        gate.draining++
        coroutineScope.launch {
            // Nested containers relay requests with further dispatches; all of them run
            // before the next frame.
            try {
                androidx.compose.runtime.withFrameNanos { }
            } finally {
                gate.draining = (gate.draining - 1).coerceAtLeast(0)
            }
            if (gate.draining > 0) return@launch
            val child = gate.focused?.takeIf { it.isAttached } ?: return@launch
            forward(child) {
                child.takeIf { it.isAttached }?.size?.let {
                    androidx.compose.ui.geometry.Rect(0f, -gate.above, it.width.toFloat(), it.height + gate.below)
                }
            }
        }
    }

    /** Passes the request on to the scroll container, in this node's coordinates. */
    private suspend fun forward(
        child: androidx.compose.ui.layout.LayoutCoordinates,
        bounds: () -> androidx.compose.ui.geometry.Rect?,
    ) {
        bringIntoView {
            val own = if (isAttached) requireLayoutCoordinates() else return@bringIntoView null
            val source = child.takeIf { it.isAttached } ?: return@bringIntoView null
            bounds()?.translate(own.localBoundingBoxOf(source, clipBounds = false).topLeft)
        }
    }
}
