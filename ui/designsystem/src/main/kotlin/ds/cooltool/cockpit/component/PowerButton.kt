package ds.cooltool.cockpit.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipPath
import ds.cooltool.cockpit.theme.CockpitMotion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.SpunDiscColors
import ds.cooltool.cockpit.effect.spunDisc
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.theme.Cockpit
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Power FAB in the FAB lab's "Spun Disc · Fine" material (assets/fab.html): a machined
 * grey disc that cross-fades to a red disc with a red bloom when [on], and a 28 dp glyph.
 * Pressing scales to .95 and dims the lens; disabled desaturates (eased, never popping).
 * While [transitioning] (starting/stopping) clicks are off but the lens is not dimmed,
 * so finishing a stop does not read as the lamp flashing back on.
 *
 * With [onDeflection] set, holding the button for the standard long-press timeout turns
 * it into a joystick: a LongPress haptic, [onHold], then the lens follows the finger
 * within [dragRadius] of its rest position and [onDeflection] receives the unit-disk
 * vector (y grows downward), `null` on release, when it springs back like [CtJoystick].
 * The lens draws outside the button bounds; [handle] exposes its offset in pixels.
 */
@Composable
fun CtPowerButton(
    on: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    stateDescription: String? = null,
    enabled: Boolean = true,
    transitioning: Boolean = false,
    size: Dp = Cockpit.sizes.power,
    dragRadius: Dp = 0.dp,
    onHold: () -> Unit = {},
    onDeflection: ((Offset?) -> Unit)? = null,
    handle: Animatable<Offset, AnimationVector2D> = remember { Animatable(Offset.Zero, Offset.VectorConverter) },
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val click by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onHold)
    val deflect by rememberUpdatedState(onDeflection)
    val joystick = onDeflection != null
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Incandescent soft start (pre-redesign behaviour): the red lens warms up from the
    // centre and spreads over 700 ms; switching off plays the same curve in reverse.
    val reveal by animateFloatAsState(
        if (on) 1f else 0f,
        motion.tween(700, CockpitMotion.EaseStandard),
        label = "power lens",
    )
    val press by animateFloatAsState(if (pressed) 1f else 0f, motion.short(), label = "power press")
    val ink by animateColorAsState(if (on) Color(0xFFFFF1EC) else Color(0xFFA8B3BA), motion.medium(), label = "power ink")
    val small = size < 56.dp
    val muted by animateFloatAsState(if (enabled || transitioning) 0f else 1f, motion.long(), label = "power muted")
    Box(
        modifier.size(size)
            .semantics {
                this.contentDescription = contentDescription
                stateDescription?.let { this.stateDescription = it }
                role = Role.Button
                if (!enabled) disabled()
                this.onClick(null) { if (enabled) click(); enabled }
            }
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyUp) return@onKeyEvent false
                if (event.key != Key.Enter && event.key != Key.NumPadEnter && event.key != Key.DirectionCenter &&
                    event.key != Key.Spacebar) return@onKeyEvent false
                click(); true
            }
            // Stays focusable while starting/stopping, so a remote press does not drop focus.
            .focusable(enabled || transitioning, interaction)
            .indication(interaction, ds.cooltool.cockpit.theme.rememberCtIndication(CircleShape))
            // Input stays on the unmoved slot so finger positions never chase the lens.
            .then(if (!enabled) Modifier else Modifier.pointerInput(joystick, dragRadius) {
                val radius = dragRadius.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val pressInteraction = PressInteraction.Press(down.position)
                    interaction.tryEmit(pressInteraction)
                    // true: tapped, false: cancelled, null: held past the long-press timeout.
                    val tapped = withTimeoutOrNull(if (joystick) viewConfiguration.longPressTimeoutMillis else Long.MAX_VALUE) {
                        var outcome: Boolean? = null
                        while (outcome == null) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            outcome = when {
                                change == null -> false
                                !change.pressed -> { change.consume(); true }
                                change.isConsumed || change.isOutOfBounds(this.size, extendedTouchPadding) -> false
                                else -> null
                            }
                        }
                        outcome
                    }
                    when (tapped) {
                        true -> { interaction.tryEmit(PressInteraction.Release(pressInteraction)); click() }
                        false -> interaction.tryEmit(PressInteraction.Cancel(pressInteraction))
                        null -> {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            // The lens stays pressed while it is dragged; released with the finger.
                            hold()
                            val center = Offset(this.size.width / 2f, this.size.height / 2f)
                            fun track(point: Offset): Offset {
                                var d = point - center
                                val length = hypot(d.x, d.y)
                                if (length > radius) d *= radius / length
                                return d
                            }
                            fun follow(point: Offset) {
                                val d = track(point)
                                scope.launch { handle.snapTo(d) }
                                if (radius > 0f) deflect?.invoke(d / radius)
                            }
                            try {
                                follow(down.position)
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) { change.consume(); break }
                                    change.consume()
                                    follow(change.position)
                                }
                            } finally {
                                interaction.tryEmit(PressInteraction.Release(pressInteraction))
                                deflect?.invoke(null)
                                scope.launch { handle.animateTo(Offset.Zero, motion.tween(180, CockpitMotion.EaseSpring)) }
                            }
                        }
                    }
                }
            }),
        contentAlignment = Alignment.Center,
    ) {
    Box(
        Modifier.matchParentSize()
            .offset { IntOffset(handle.value.x.roundToInt(), handle.value.y.roundToInt()) }
            .scale(1f - .05f * press)
            // Red bloom around the lit lens. A radial fade, not `dropShadow`: the blurred
            // shadow was cut off square at its layer bounds, a visible box over the bar.
            .drawBehind {
                if (reveal <= 0f) return@drawBehind
                val lens = this.size.minDimension / 2
                val reach = lens + 40.dp.toPx()
                val a = .25f * reveal
                drawCircle(
                    Brush.radialGradient(
                        0f to c.powerGlow.copy(alpha = a), lens / reach to c.powerGlow.copy(alpha = a),
                        (lens + 9.dp.toPx()) / reach to c.powerGlow.copy(alpha = a * .5f),
                        (lens + 20.dp.toPx()) / reach to c.powerGlow.copy(alpha = a * .16f),
                        1f to Color.Transparent, center = center, radius = reach,
                    ),
                    radius = reach,
                )
            }
            // The mockup's 1 dp black ring is dropped (it read as a dark rim in the
            // cradle); the drop shadow stays below the lens only, softer than `.fab`.
            .dropShadow(
                CircleShape,
                Shadow(16.dp - 8.dp * press, Color.Black, spread = (-8).dp + 2.dp * press,
                    offset = DpOffset(0.dp, 10.dp - 6.dp * press), alpha = .55f),
            )
            .graphicsLayer {
                if (muted > 0f) {
                    // `filter: saturate(.2) brightness(.7)`, faded in by [muted].
                    val matrix = ColorMatrix().apply { setToSaturation(1f - .8f * muted) }
                    val k = 1f - .3f * muted
                    for (i in 0..2) for (j in 0..2) matrix[i, j] = matrix[i, j] * k
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(matrix)
                }
            }
            .drawWithCache {
                val disc = spunDisc()
                val off = c.powerOff.let { SpunDiscColors.fromTones(it[0], it[1], it[2]) }
                val lit = c.powerOn.let { SpunDiscColors.fromTones(it[0], it[1], it[2]) }
                onDrawBehind {
                    val dim = 1f - .18f * press
                    with(disc) {
                        drawSpunBase(off.dimmed(dim))
                        if (reveal > 0f) {
                            // First-version soft start: the whole red disc fades in while a
                            // feathered bloom expands from the centre (no masking layer).
                            drawSpunBase(lit.dimmed(dim), alpha = reveal)
                            // Warming: the bloom peaks mid-way and fades as the disc settles.
                            // Cooling: no second flare — the glow contracts to the centre and
                            // dims together with the disc, like a filament going out.
                            val bloom = face * (if (on) .2f + reveal * 1.4f else .2f + reveal * .8f)
                            val bloomAlpha = 4f * reveal * (1f - reveal) * if (on) 1f else .55f
                            clipPath(faceClip) {
                                drawCircle(
                                    Brush.radialGradient(
                                        listOf(c.powerOn[0].copy(alpha = .65f), c.powerGlow.copy(alpha = .25f), Color.Transparent),
                                        center = center, radius = bloom,
                                    ),
                                    radius = bloom, center = center, alpha = bloomAlpha.coerceIn(0f, 1f),
                                )
                            }
                        }
                        // The machined grain sits above both states, so it never cross-fades.
                        drawSpunGrain()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val glyph = if (small) 20.dp else 28.dp
        if (reveal > 0f) {
            // `drop-shadow(0 0 4px rgba(255,200,190,.8))` behind the lit glyph.
            CtIcon(CockpitIcon.Power, null, Modifier.graphicsLayer { alpha = reveal * .8f; renderEffect = blur4() },
                size = glyph, tint = Color(0xFFFFC8BE), stroke = 2.25.dp)
        }
        CtIcon(CockpitIcon.Power, null, size = glyph, tint = ink, stroke = 2.25.dp)
    }
    }
}

private fun androidx.compose.ui.graphics.GraphicsLayerScope.blur4(): androidx.compose.ui.graphics.RenderEffect? =
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        val r = 4.dp.toPx()
        androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal)
    } else null
