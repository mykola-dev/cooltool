package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import ds.cooltool.cockpit.effect.well
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.SpunDiscColors
import ds.cooltool.cockpit.effect.spunDisc
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cockpit joystick: a deep bowl with 36 ticks and a spun-metal accent handle. While held,
 * [onDeflection] receives the handle vector inside the unit disk (y grows downward);
 * `null` on release, when the handle springs back to center in 180 ms.
 * [onNudge] receives keyboard/TalkBack steps (Shift = ×10).
 */
@Composable
fun CtJoystick(
    contentDescription: String,
    onDeflection: (Offset?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 232.dp,
    stateDescription: String? = null,
    onNudge: ((dx: Int, dy: Int) -> Unit)? = null,
    controllerEditing: Boolean = false,
    onControllerEditingChange: (Boolean) -> Unit = {},
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val television = ds.cooltool.cockpit.theme.isTelevision
    val focus = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val deflect by rememberUpdatedState(onDeflection)
    val nudge by rememberUpdatedState(onNudge)
    val handle = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val handleSize = 64.dp
    val radiusPx = with(density) { (size / 2 - handleSize / 2 - 10.dp).toPx() }

    fun keyNudge(dx: Int, dy: Int) {
        nudge?.invoke(dx, dy)
        if (motion.reduced) return
        scope.launch {
            val kick = with(density) { 14.dp.toPx() }
            handle.snapTo(Offset(Integer.signum(dx) * kick, Integer.signum(dy) * kick))
            handle.animateTo(Offset.Zero, motion.tween(120))
        }
    }

    val moveLeft = stringResource(R.string.move_left)
    val moveRight = stringResource(R.string.move_right)
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)
    Box(
        modifier.size(size + 18.dp).alpha(if (enabled) 1f else .4f)
            .semantics {
                this.contentDescription = contentDescription
                stateDescription?.let { this.stateDescription = it }
                if (enabled && onNudge != null) customActions = listOf(
                    CustomAccessibilityAction(moveLeft) { keyNudge(-1, 0); true },
                    CustomAccessibilityAction(moveRight) { keyNudge(1, 0); true },
                    CustomAccessibilityAction(moveUp) { keyNudge(0, -1); true },
                    CustomAccessibilityAction(moveDown) { keyNudge(0, 1); true },
                )
            }
            .onPreviewKeyEvent { event ->
                if (enabled && television && (event.key == Key.DirectionCenter || event.key == Key.Enter ||
                    event.key == Key.NumPadEnter)) {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0)
                        onControllerEditingChange(!controllerEditing)
                    return@onPreviewKeyEvent true
                }
                if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (television && !controllerEditing) return@onPreviewKeyEvent false
                val n = if (event.isShiftPressed) 10
                    else if (television) (1 + event.nativeKeyEvent.repeatCount / 5).coerceAtMost(20) else 1
                when (event.key) {
                    Key.DirectionLeft -> keyNudge(-n, 0)
                    Key.DirectionRight -> keyNudge(n, 0)
                    Key.DirectionUp -> keyNudge(0, -n)
                    Key.DirectionDown -> keyNudge(0, n)
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .onFocusChanged { if (!it.isFocused) onControllerEditingChange(false) }
            .indication(focus, ds.cooltool.cockpit.theme.rememberCtIndication(CircleShape))
            .then(if (television && controllerEditing) Modifier.border(3.dp, c.accent, CircleShape) else Modifier)
            .focusable(enabled, focus),
        contentAlignment = Alignment.Center,
    ) {
        // Outer rings: 1 dp line, 8 dp surface rim, 1 dp strong line, then the bowl.
        Box(
            Modifier.size(size + 18.dp)
                .dropShadow(CircleShape, Shadow(18.dp, Color.Black, spread = (-6).dp, offset = DpOffset(0.dp, 8.dp), alpha = .8f))
                .background(c.line, CircleShape).padding(1.dp)
                .background(c.surface, CircleShape).padding(8.dp)
                .background(c.lineStrong, CircleShape).padding(1.dp)
                .joystickBowl()
                .then(if (!enabled) Modifier else Modifier.pointerInput(radiusPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val center = Offset(this.size.width / 2f, this.size.height / 2f)
                        fun track(point: Offset): Offset {
                            var d = point - center
                            val length = hypot(d.x, d.y)
                            if (length > radiusPx) d *= radiusPx / length
                            return d
                        }
                        val grab = (handleSize / 2 + 8.dp).toPx()
                        if ((down.position - center).getDistance() > grab + radiusPx) return@awaitEachGesture
                        down.consume()
                        scope.launch { handle.snapTo(track(down.position)) }
                        deflect(track(down.position) / radiusPx)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                val d = track(change.position)
                                scope.launch { handle.snapTo(d) }
                                deflect(d / radiusPx)
                            }
                        } finally {
                            deflect(null)
                            scope.launch { handle.animateTo(Offset.Zero, motion.tween(180, CockpitMotion.EaseSpring)) }
                        }
                    }
                }),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(size)) {
                val s = this.size.width / 100f
                for (i in 0 until 36) {
                    val a = Math.toRadians(i * 10.0)
                    val major = i % 9 == 0
                    val r1 = (50 - if (major) 4.5f else 2.5f) * s
                    val r2 = 49 * s
                    val o = Offset(this.size.width / 2, this.size.height / 2)
                    drawLine(
                        if (major) c.accent else c.lineStrong,
                        o + Offset((r1 * cos(a)).toFloat(), (r1 * sin(a)).toFloat()),
                        o + Offset((r2 * cos(a)).toFloat(), (r2 * sin(a)).toFloat()),
                        (if (major) .8f else .5f) * s,
                    )
                }
            }
            JoystickHandle(
                Modifier.offset { IntOffset(handle.value.x.roundToInt(), handle.value.y.roundToInt()) }.size(handleSize),
            )
        }
    }
}

/** The joystick's recessed bowl: radial base with a dark centre and three inner shadows. */
@Composable
private fun Modifier.joystickBowl(): Modifier {
    val c = Cockpit.colors
    // Lifted from the mockup's surface-2 bowl (maintainer request): lighter base, a
    // shallower dark centre and a brighter rim.
    val base = c.surface3
    val bowlCenter = lerp(base, Color.Black, .14f)
    val bowlRim = lerp(base, Color.White, .07f)
    return background(Brush.radialGradient(0f to bowlCenter, .7f to base, 1f to bowlRim), CircleShape)
        .innerShadow(CircleShape, Shadow(22.dp, Color.Black, offset = DpOffset(0.dp, 10.dp), alpha = .6f))
        .innerShadow(CircleShape, Shadow(14.dp, Color.Black, spread = 2.dp, alpha = .42f))
        .innerShadow(CircleShape, Shadow(0.dp, Color.White, offset = DpOffset(0.dp, (-2).dp), alpha = .05f))
}

/**
 * Mega-button substrate (mockup `mega-substrate-variants.html`, variant A "well"): the
 * joystick bowl with a 1 dp strong ring and 36 edge ticks (accent on the four axes),
 * sized by the caller to the handle travel plus the handle radius. Draw it under the
 * handle; [reveal] (0..1) fades it in while it grows from 40 %.
 */
@Composable
fun CtJoystickWell(reveal: Float, modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    if (reveal <= 0f) return
    Box(
        modifier
            .graphicsLayer { alpha = reveal.coerceIn(0f, 1f); scaleX = .4f + .6f * reveal; scaleY = scaleX }
            // `0 0 0 1px line-strong, 0 -8px 24px rgba(0,0,0,.55)`
            .dropShadow(CircleShape, Shadow(24.dp, Color.Black, offset = DpOffset(0.dp, (-8).dp), alpha = .55f))
            .background(c.lineStrong, CircleShape).padding(1.dp)
            .joystickBowl()
            .drawBehind {
                val o = Offset(size.width / 2, size.height / 2)
                val r = size.minDimension / 2 - 1.dp.toPx()
                for (i in 0 until 36) {
                    val a = Math.toRadians(i * 10.0)
                    val major = i % 9 == 0
                    val r1 = r - (if (major) 10.dp else 5.dp).toPx()
                    val u = Offset(cos(a).toFloat(), sin(a).toFloat())
                    drawLine(if (major) c.accent else c.lineStrong, o + u * r1, o + u * r,
                        (if (major) 1.5.dp else 1.dp).toPx())
                }
            },
    )
}

@Composable
private fun JoystickHandle(modifier: Modifier) {
    val c = Cockpit.colors
    // Mockup `.joy-handle` in the FAB's "Spun Disc · Fine" material: accent rim
    // (accent-strong·70 % white → accent·35 %), accent face and the machined grain.
    val colors = SpunDiscColors(
        rimTop = lerp(c.accentStrong, Color.White, .3f),
        rimBottom = lerp(c.accent, Color.Black, .65f),
        faceCenter = lerp(c.accent, Color.White, .12f),
        faceEdge = lerp(c.accent, Color.Black, .22f),
    )
    Box(
        modifier
            .dropShadow(CircleShape, Shadow(22.dp, Color.Black, spread = (-6).dp, offset = DpOffset(0.dp, 14.dp), alpha = .85f))
            .dropShadow(CircleShape, Shadow(0.dp, Color.Black, spread = 1.dp, alpha = .6f))
            .drawWithCache {
                val disc = spunDisc()
                onDrawBehind {
                    with(disc) {
                        drawSpunBase(colors)
                        drawSpunGrain()
                    }
                }
            },
    )
}

/** Two stat boxes under the joystick (Offset X / Offset Y). */
@Composable
fun CtJoystickReadout(xLabel: String, xValue: String, yLabel: String, yValue: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(xLabel to xValue, yLabel to yValue).forEach { (label, value) ->
            val c = Cockpit.colors
            Column(
                Modifier.weight(1f).well(Cockpit.shapes.regular, ring = c.line).padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                CtText(label, Cockpit.type.caption, color = c.fg3)
                CtText(value, Cockpit.type.vernierValue.copy(style = Cockpit.type.vernierValue.style.copy(
                    fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp))), maxLines = 1)
            }
        }
    }
}
