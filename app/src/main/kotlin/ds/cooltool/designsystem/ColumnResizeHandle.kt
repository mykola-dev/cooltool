package ds.cooltool.designsystem

import ds.cooltool.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What a resize handle is called and its accessibility actions. */
data class ResizeLabels(val name: String, val widen: String, val narrow: String)

/** Narrow input-only target centered in a column gap; the region draws one continuous rule. */
@Composable
fun ColumnResizeHandle(
    index: Int, width: Dp, resizing: (Boolean) -> Unit, resizeColumn: (Int, Float) -> Unit,
    modifier: Modifier = Modifier,
    widthRange: ClosedFloatingPointRange<Float> = 32f..600f,
    resizeStepDp: Float = 8f,
    /** True from finger down until up on this handle, before the long press arms the resize. */
    pressed: (Boolean) -> Unit = {},
    /** Spoken name and accessibility actions; columns by default. */
    labels: ResizeLabels? = null,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val resize = labels?.name ?: stringResource(R.string.column_resize, index + 1)
    val widen = labels?.widen ?: stringResource(R.string.column_widen)
    val narrow = labels?.narrow ?: stringResource(R.string.column_narrow)
    val latestResize by rememberUpdatedState(resizeColumn)
    val latestResizing by rememberUpdatedState(resizing)
    val latestPressed by rememberUpdatedState(pressed)
    val latestWidth by rememberUpdatedState(width)
    // Resizing recomputes the range; keying the gesture on it would cancel the drag mid-move.
    val latestRange by rememberUpdatedState(widthRange)
    var active by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (active) latestResizing(false) } }
    Box(modifier.width(SettingsGeometry.columnResizeTouchWidth).height(48.dp)
        .semantics {
            contentDescription = resize
            customActions = listOf(
                CustomAccessibilityAction(widen) {
                    latestResize(index, (latestWidth.value + resizeStepDp).coerceIn(latestRange)); true
                },
                CustomAccessibilityAction(narrow) {
                    latestResize(index, (latestWidth.value - resizeStepDp).coerceIn(latestRange)); true
                },
            )
        }
        .pointerInput(index, density.density) {
            awaitEachGesture {
                // Initial pass: tell the card-drag detector (an ancestor, Main pass) that this
                // touch belongs to the handle before it hit-tests the overlapping card edge.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                latestPressed(true)
                try {
                    // Like card dragging: a long press arms the resize (with haptic feedback), so a
                    // quick swipe across the gap still scrolls instead of resizing.
                    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    press.consume()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    var pending = latestWidth.value
                    val range = latestRange
                    active = true
                    latestResizing(true)
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == press.id } ?: break
                        if (!change.pressed) { change.consume(); break }
                        if (event.changes.count { it.pressed } != 1) break
                        pending = (pending + with(density) { change.positionChange().x.toDp().value })
                            .coerceIn(range)
                        change.consume()
                        latestResize(index, pending)
                    }
                } finally {
                    latestPressed(false)
                    if (active) {
                        active = false
                        latestResizing(false)
                    }
                }
            }
        })
}
