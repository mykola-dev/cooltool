package ds.cooltool

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import kotlin.math.abs

/**
 * Rows reordered by drag and drop (Profiles, Sensors): a long press lifts a row, dragging moves it
 * while its neighbors make room, and the drop calls [move] with the new index. A long press released
 * without dragging calls [longPress] instead (a context menu) and never also counts as a tap.
 * The dropped order shows at once and stays until [keys] match it; it is dropped when [saving] ends,
 * so a failed save never outlives it. [spacing] separates rows and moves with them.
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
    var dragDy by remember { mutableFloatStateOf(0f) }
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
                .graphicsLayer {
                    translationY = if (lifted) dragDy else offset.value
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
                                if (shown.size > 1) dragDy += change.positionChangeIgnoreConsumed().y
                                if (abs(dragDy) > slop) moved = true
                                change.consume()
                            }
                        } finally {
                            val start = shown.indexOf(id)
                            val end = reorderTarget(shown, start, dragDy) { heights[it] ?: 0 }
                            dragging = null
                            dragDy = 0f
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
