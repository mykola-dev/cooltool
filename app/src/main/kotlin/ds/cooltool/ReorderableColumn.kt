package ds.cooltool

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.designsystem.LocalBottomBarInset
import kotlin.math.abs
import kotlin.math.min

/**
 * Rows reordered by drag and drop (Profiles, Sensors): a long press lifts a row, dragging moves it
 * while its neighbors make room, and the drop calls [move] with the new index. A long press released
 * without dragging calls [longPress] instead (a context menu) and never also counts as a tap.
 * The dropped order shows at once and stays until [keys] match it; it is dropped when [saving] ends,
 * so a failed save never outlives it. [spacing] separates rows and moves with them.
 * Inside [ProvideReorderAutoScroll] a row held near the top or bottom edge scrolls its container.
 */
@Composable
internal fun ReorderableColumn(
    keys: List<String>,
    enabled: Boolean,
    saving: Boolean,
    move: (key: String, index: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    longPress: ((String) -> Unit)? = null,
    row: @Composable (key: String, index: Int, last: Boolean, modifier: Modifier, lifted: Boolean) -> Unit,
) {
    val rows = rememberReorderableRows(keys, enabled, saving, move, spacing, longPress, row)
    Column(modifier) {
        rows.keys.forEachIndexed { index, id -> key(id) { rows.item(index) } }
    }
}

internal class ReorderableRows(val keys: List<String>, val item: @Composable (Int) -> Unit)

/** Section-scoped drag state survives disposal of individual lazy items. */
@Composable
internal fun rememberReorderableRows(
    keys: List<String>,
    enabled: Boolean,
    saving: Boolean,
    move: (String, Int) -> Unit,
    spacing: Dp = 0.dp,
    longPress: ((String) -> Unit)? = null,
    row: @Composable (key: String, index: Int, last: Boolean, modifier: Modifier, lifted: Boolean) -> Unit,
): ReorderableRows {
    var optimistic by remember { mutableStateOf<List<String>?>(null) }
    val shown = optimistic?.takeIf { it.toSet() == keys.toSet() && it != keys } ?: keys
    if (optimistic != null && shown == keys) optimistic = null
    LaunchedEffect(saving) { if (!saving) optimistic = null }
    var dragging by remember { mutableStateOf<String?>(null) }
    // Content-space displacement of the lifted row: the finger's travel plus what auto-scroll moved.
    var dragDy by remember { mutableFloatStateOf(0f) }
    val track = remember { DragTrack() }
    val heights = remember { mutableStateMapOf<String, Int>() }
    val from = shown.indexOf(dragging)
    // Translation reads every pointer delta in the layer. Recompose only on crossing a row.
    val target by remember(shown, from) {
        derivedStateOf { if (from < 0) -1 else reorderTarget(shown, from, dragDy) { heights[it] ?: 0 } }
    }
    val draggedHeight = dragging?.let { heights[it] } ?: 0
    val motion = Cockpit.motion
    val lift = Cockpit.colors.surface3
    val haptics = LocalHapticFeedback.current
    val currentMove by rememberUpdatedState(move)
    val currentLongPress by rememberUpdatedState(longPress)
    val density = LocalDensity.current
    val edgeZone = with(density) { AutoScrollEdge.toPx() }
    val maxSpeed = with(density) { AutoScrollMaxSpeed.toPx() }
    return ReorderableRows(shown) { index ->
        val id = shown[index]
        val shift = when {
            from < 0 || index == from -> 0
            index in (from + 1)..target -> -draggedHeight
            index in target until from -> draggedHeight
            else -> 0
        }
        // A new order (the drop) starts every row at rest: its layout slot already moved.
        val offset = remember(shown) { Animatable(0f) }
        LaunchedEffect(offset, shift) {
            if (offset.value != shift.toFloat()) offset.animateTo(shift.toFloat(), motion.medium())
        }
        val lifted = id == dragging
        val last = index == shown.lastIndex
        val slot = remember { SlotRef() }
        val auto = LocalReorderAutoScroll.current
        // A lazy list keeps the lifted row composed after auto-scroll carries its slot out of view,
        // so the gesture survives; it may place that slot anywhere beyond the viewport.
        val pinnable = LocalPinnableContainer.current
        DisposableEffect(lifted, pinnable) {
            val handle = if (lifted) pinnable?.pin() else null
            onDispose { handle?.release() }
        }
        LaunchedEffect(lifted, auto) {
            if (!lifted || auto == null) return@LaunchedEffect
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val seconds = ((now - previous) / 1e9f).coerceAtMost(.05f)
                previous = now
                val view = auto.viewport ?: continue
                if (!track.armed) continue
                val speed = autoScrollSpeed(track.fingerY0 + track.fingerDy, view.top,
                    view.bottom - auto.obscuredBottom, edgeZone, maxSpeed)
                if (speed != 0f) dragDy += auto.state.scrollBy(speed * seconds)
            }
        }
        // Like a lifted editor card: the row rises with a spring and settles back after the drop.
        val rise = remember { Animatable(0f) }
        LaunchedEffect(lifted) {
            rise.animateTo(if (lifted) 1f else 0f,
                if (lifted) motion.medium(CockpitMotion.EaseSpring) else motion.tween(180))
        }
        Column(
            Modifier
                .zIndex(if (lifted || rise.isRunning) 1f else 0f)
                .onSizeChanged { heights[id] = it.height }
                .onPlaced { slot.coords = it }
                // The lifted row follows the finger from where its slot is now placed, which
                // scrolling moves, so it is drawn under the finger rather than offset from the slot.
                .drawWithContent {
                    val dy = if (lifted) {
                        dragDy // Redraw on every scroll step as well as on finger moves.
                        val top = slot.coords?.takeIf { it.isAttached }?.positionInRoot()?.y
                        if (top == null) 0f else track.slotTop0 + track.fingerDy - top
                    } else 0f
                    translate(top = dy) { this@drawWithContent.drawContent() }
                }
                .graphicsLayer {
                    translationY = if (lifted) 0f else offset.value
                    val p = rise.value
                    scaleX = 1f + .03f * p
                    scaleY = 1f + .03f * p
                    shadowElevation = 16.dp.toPx() * p.coerceAtLeast(0f)
                }
                // Opaque while lifted, so the rows it passes never show through it.
                .drawBehind {
                    val p = rise.value.coerceIn(0f, 1f)
                    if (p > 0f) drawRect(lift, alpha = p)
                }
                .pointerInput(id, enabled, shown, longPress != null) {
                    if (!enabled || (shown.size < 2 && longPress == null)) return@pointerInput
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragging = id
                        dragDy = 0f
                        track.start(slot.coords, held.position.y)
                        var moved = false
                        var dropped = false
                        try {
                            while (true) {
                                // The Initial pass runs before the row's own click handling,
                                // so the release after a long press is never also a tap.
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == held.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    dropped = true
                                    break
                                }
                                if (shown.size > 1) {
                                    val dy = change.positionChangeIgnoreConsumed().y
                                    track.fingerDy += dy
                                    dragDy += dy
                                }
                                if (abs(track.fingerDy) > slop) moved = true
                                // Auto-scroll waits for a real drag, so lifting an edge row stays put.
                                track.armed = moved
                                change.consume()
                            }
                        } finally {
                            val start = shown.indexOf(id)
                            val end = reorderTarget(shown, start, dragDy) { heights[it] ?: 0 }
                            dragging = null
                            dragDy = 0f
                            track.armed = false
                            if (dropped && moved && end != start) {
                                optimistic = shown.toMutableList().apply { add(end, removeAt(start)) }
                                currentMove(id, end)
                            } else if (dropped && !moved) currentLongPress?.invoke(id)
                        }
                    }
                }
                .padding(bottom = if (last) 0.dp else spacing),
        ) {
            row(id, index, last, Modifier.fillMaxWidth(), lifted)
        }
    }
}

/** Auto-scroll for reorderable rows inside one scrolling container ([state]). */
@Stable
internal class ReorderAutoScroll(val state: ScrollableState) {
    /** The container's visible bounds in root coordinates. */
    internal var viewport: Rect? = null
    /** The part of [viewport] covered by the bottom bar, in px. */
    internal var obscuredBottom = 0f
}

private val LocalReorderAutoScroll = staticCompositionLocalOf<ReorderAutoScroll?> { null }

/**
 * Lets reorderable rows in [content] scroll the container that [state] drives; attach the
 * modifier passed to [content] to that container, ahead of its scroll modifier.
 */
@Composable
internal fun ProvideReorderAutoScroll(state: ScrollableState, content: @Composable (viewport: Modifier) -> Unit) {
    val auto = remember(state) { ReorderAutoScroll(state) }
    auto.obscuredBottom = with(LocalDensity.current) { LocalBottomBarInset.current.toPx() }
    val viewport = remember(auto) { Modifier.onGloballyPositioned { auto.viewport = it.boundsInRoot() } }
    CompositionLocalProvider(LocalReorderAutoScroll provides auto) { content(viewport) }
}

private class SlotRef { var coords: LayoutCoordinates? = null }

/** One drag gesture's finger, in root coordinates, and where its row's slot was at the lift. */
private class DragTrack {
    var fingerY0 = 0f
    var slotTop0 = 0f
    var fingerDy by mutableFloatStateOf(0f)
    var armed = false

    fun start(coords: LayoutCoordinates?, grabY: Float) {
        slotTop0 = coords?.takeIf { it.isAttached }?.positionInRoot()?.y ?: 0f
        fingerY0 = slotTop0 + grabY
        fingerDy = 0f
        armed = false
    }
}

private val AutoScrollEdge = 64.dp
private val AutoScrollMaxSpeed = 1400.dp // per second

/**
 * Auto-scroll speed in px per second for a finger at [y] in a viewport from [top] to [bottom]:
 * zero away from the edges, rising linearly across the [zone] beside an edge to [max] at and past it.
 * Negative scrolls toward the start.
 */
internal fun autoScrollSpeed(y: Float, top: Float, bottom: Float, zone: Float, max: Float): Float {
    if (bottom <= top) return 0f
    val z = min(zone, (bottom - top) / 3f)
    if (z <= 0f) return 0f
    return when {
        y < top + z -> -max * ((top + z - y) / z).coerceAtMost(1f)
        y > bottom - z -> max * ((y - (bottom - z)) / z).coerceAtMost(1f)
        else -> 0f
    }
}

/**
 * Where the row at [from], dragged by [dy] px, lands: it passes a neighbor once it has moved
 * over half of that neighbor's height, so unequal rows swap at their visual middle.
 */
internal fun reorderTarget(ids: List<String>, from: Int, dy: Float, height: (String) -> Int): Int {
    if (from !in ids.indices || dy == 0f) return from
    // An uncomposed neighbor has no measured height yet. Use the lifted row's
    // height for that slot, otherwise one pixel could skip the entire tail.
    val fallback = height(ids[from])
    var target = from
    var remaining = abs(dy)
    val direction = if (dy > 0) 1 else -1
    while (target + direction in ids.indices) {
        val next = height(ids[target + direction]).takeIf { it > 0 } ?: fallback
        if (next <= 0 || remaining <= next / 2f) break
        remaining -= next
        target += direction
    }
    return target
}
