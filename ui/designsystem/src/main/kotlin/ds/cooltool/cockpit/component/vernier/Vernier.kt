package ds.cooltool.cockpit.component.vernier

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtHelp
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.cockpit.theme.CockpitShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/**
 * Vernier: the Cockpit replacement for sliders. A horizontal ruler slides under a
 * fixed accent needle; it supports two-sided, one-sided and open ranges, inertia,
 * step snapping, limit feedback, reset to [default], haptic ticks, keyboard and
 * TalkBack actions.
 *
 * [onValueChange] fires once per distinct quantized value while the finger moves the scale; a fling
 * or snap only turns the wheel (with ticks) and reports the value once, when it stops.
 * [onValueChangeFinished] fires when motion settles; use it for expensive commits.
 *
 * [speed] gears the drag: 2 moves the value twice as far for the same swipe (coarse,
 * long ranges), 0.5 half as far (precise). Tick spacing stays [pxPerStep] either way.
 * [showRange] adds the "min – max" caption under the title (on by default).
 * The value text deliberately does not bounce per step: at drag speed that read as jitter.
 */
@Composable
fun Vernier(
    value: Float,
    onValueChange: (Float) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    range: VernierRange = VernierRange(0f, 100f),
    step: Float = 1f,
    default: Float? = null,
    unit: String = "",
    formatter: ((Float) -> String)? = null,
    pxPerStep: Dp = 16.dp,
    speed: Float = 1f,
    showRange: Boolean = true,
    help: String? = null,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    /** Replaces the computed range caption (and shows it), for wheels over non-numeric detents. */
    rangeLabel: String? = null,
    /** Replaces the formatted [default] beside Reset, for a detent whose own text says more than its value. */
    resetText: String? = null,
    /** Leading glyph in the title color, vertically centred against the title block. */
    icon: CockpitIcon? = null,
) {
    val c = Cockpit.colors
    val television = ds.cooltool.cockpit.theme.isTelevision
    val type = Cockpit.type
    val motion = Cockpit.motion
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    require(speed > 0f) { "speed must be positive" }
    val stepPx = with(LocalDensity.current) { pxPerStep.toPx() }
    val decimals = VernierPhysics.decimalsOf(step)
    val format: (Float) -> String = { value ->
        compactVernierUnits(formatter?.invoke(value)
            ?: String.format(Locale.getDefault(), "%.${decimals}f", value))
    }
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)

    val physics = remember(range, step) { VernierPhysics(range, step, value) }
    var position by remember(physics) { mutableFloatStateOf(physics.position) }
    var emitted by remember(physics) { mutableFloatStateOf(physics.value) }
    // The last value passed to onValueChange; a fling only turns the scale and reports when it stops.
    var reported by remember(physics) { mutableFloatStateOf(physics.value) }
    var interacting by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var limits by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }

    LaunchedEffect(value, physics) {
        if (!interacting && value != emitted) {
            physics.jumpTo(value)
            position = physics.position
            emitted = physics.value
            reported = physics.value
        }
    }
    LaunchedEffect(limits) {
        if (limits == 0 || motion.reduced) return@LaunchedEffect
        shake.animateTo(0f, keyframes {
            durationMillis = 260
            -3f at 78 using CockpitMotion.EaseOut
            2f at 156 using CockpitMotion.EaseOut
        })
    }

    /** Passes the shown value on, once per value. */
    fun report() {
        if (emitted != reported) {
            reported = emitted
            change(emitted)
        }
    }

    /**
     * Shows the value under the needle (with a tick). Under the finger it is also reported at
     * once; while the scale moves by itself (fling, snap) only the wheel turns, and the value is
     * reported when it stops, so a live setting is not rewritten for every passing step.
     */
    fun emit(live: Boolean = true) {
        val v = physics.value
        if (v != emitted) {
            emitted = v
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
        if (live) report()
    }

    fun limit() {
        haptics.performHapticFeedback(HapticFeedbackType.Reject)
        limits++
    }

    suspend fun settle(target: Float, hitBound: Boolean) {
        if (hitBound) limit()
        val from = physics.position
        val duration = if (motion.reduced) 0f else 180f
        if (duration > 0f && from != target) {
            val start = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val k = ((now - start) / 1_000_000f / duration).coerceIn(0f, 1f)
                val eased = 1f - (1f - k).pow(3)
                physics.setAnimatedPosition(from + (target - from) * eased)
                position = physics.position
                emit(live = false)
                if (k >= 1f) break
            }
        }
        physics.setAnimatedPosition(target)
        position = target
        emit()
        interacting = false
        finished?.invoke()
    }

    // A fling cut short (a new touch, Reset, the screen closing) still reports where it got to.
    suspend fun fling() = try {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val frame = physics.fling((now - last) / 1_000_000f)
            last = now
            position = physics.position
            emit(live = false)
            if (frame is VernierPhysics.FlingFrame.Stopped) {
                settle(frame.target, frame.hitBound)
                break
            }
        }
    } finally {
        report()
    }

    fun setValue(target: Float) {
        job?.cancel()
        interacting = true
        val hit = range.outside(target)
        job = scope.launch { settle(range.clamp(physics.quantize(target)), hit) }
    }

    val defaultText = resetText?.let(::compactVernierUnits) ?: default?.let(format)
    val reset = default?.let { d -> { setValue(d) } }
    val resetEnabled = enabled && default != null && emitted != default

    val rangeText = rangeLabel?.let(::compactVernierUnits) ?: buildString {
        append(range.min?.let(format) ?: "−∞")
        append(" – ")
        append(range.max?.let(format) ?: "∞")
        if (unit.isNotEmpty() && formatter == null) append(unit)
    }
    val valueText = format(emitted) + if (unit.isNotEmpty() && formatter == null) unit else ""

    // Bottom padding keeps stacked Verniers from reading as one block.
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else .38f).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            // Without the range caption the title centres against the Reset button.
            if (icon != null) {
                CtIcon(icon, null, size = 20.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                CtText(title, type.body)
                if (showRange || rangeLabel != null) CtText(rangeText, type.dataSmall, color = c.fg3)
            }
            if (defaultText != null) ResetAction(defaultText, resetEnabled, title) { reset?.invoke() }
        }

        val focus = remember { MutableInteractionSource() }
        val focused by focus.collectIsFocusedAsState()
        val increase = stringResource(R.string.increase)
        val decrease = stringResource(R.string.decrease)
        val resetTo = defaultText?.let { stringResource(R.string.reset_to, it) }
        val bodyShape = CockpitShapes.regular
        Box(
            Modifier.fillMaxWidth().height(72.dp)
                .offset { IntOffset(shake.value.dp.roundToPx(), 0) }
                // Brighter centre band than the mockup's nav-bottom (maintainer request).
                .background(Brush.verticalGradient(listOf(c.well, androidx.compose.ui.graphics.lerp(c.well, c.surface2, .45f), c.well)), bodyShape)
                .innerShadow(bodyShape, Shadow(6.dp, Color.Black, spread = 1.dp, alpha = .8f))
                .innerShadow(bodyShape, Shadow(3.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .35f))
                .border(if (focused) 2.dp else 1.dp, if (focused) c.accent else c.line, bodyShape)
                .clip(bodyShape)
                .clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = valueText
                    if (range.min != null && range.max != null) {
                        progressBarRangeInfo = ProgressBarRangeInfo(emitted, range.min..range.max)
                    }
                    if (enabled) {
                        setProgress { target -> setValue(target); true }
                        customActions = buildList {
                            add(CustomAccessibilityAction(increase) { setValue(emitted + step); true })
                            add(CustomAccessibilityAction(decrease) { setValue(emitted - step); true })
                            if (default != null && resetTo != null) add(CustomAccessibilityAction(resetTo) { setValue(default); true })
                        }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // On TV, vertical arrows leave the ruler and keep the page navigable.
                    if (television && (event.key == Key.DirectionUp || event.key == Key.DirectionDown))
                        return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionRight, Key.DirectionUp -> setValue(emitted + step)
                        Key.DirectionLeft, Key.DirectionDown -> setValue(emitted - step)
                        Key.PageUp -> setValue(emitted + step * 10)
                        Key.PageDown -> setValue(emitted - step * 10)
                        Key.MoveHome -> range.min?.let(::setValue) ?: return@onPreviewKeyEvent false
                        Key.MoveEnd -> range.max?.let(::setValue) ?: return@onPreviewKeyEvent false
                        Key.Delete, Key.Backspace -> default?.let(::setValue) ?: return@onPreviewKeyEvent false
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .focusable(enabled, focus)
                .then(if (!enabled) Modifier else Modifier.pointerInput(physics, stepPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val wasMoving = job?.isActive == true
                        job?.cancel()
                        // Vertical drags fall through to the page scroll.
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (start == null) {
                            if (wasMoving) job = scope.launch { settle(range.clamp(physics.quantize(physics.position)), false) }
                            return@awaitEachGesture
                        }
                        interacting = true
                        physics.startDrag()
                        var time = start.uptimeMillis
                        // Consuming keeps the drag away from parent pagers.
                        horizontalDrag(start.id) { move ->
                            val dt = (move.uptimeMillis - time).toFloat()
                            time = move.uptimeMillis
                            physics.drag(move.positionChange().x * speed, dt, stepPx)
                            move.consume()
                            position = physics.position
                            emit()
                        }
                        job = scope.launch {
                            when (val release = physics.release(motion.reduced)) {
                                is VernierPhysics.Release.SettleTo -> settle(release.target, release.hitBound)
                                VernierPhysics.Release.Fling -> fling()
                            }
                        }
                    }
                }),
        ) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                    .then(if (reset != null && enabled) Modifier.pointerInput(reset) {
                        detectTapGestures(onDoubleTap = { reset() })
                    } else Modifier),
                verticalAlignment = Alignment.Bottom,
            ) {
                CtText(format(emitted), type.vernierValue, color = c.accent, maxLines = 1)
                if (unit.isNotEmpty() && formatter == null) {
                    CtText(unit, type.data, Modifier.padding(bottom = 3.dp), color = c.fg2)
                }
            }
            Canvas(Modifier.align(Alignment.TopCenter).padding(top = 34.dp).size(12.dp, 7.dp)
                .dropShadow(CockpitShapes.small, Shadow(4.dp, c.accentSoft))) {
                drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height); close() }, c.accent)
            }
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(30.dp)) {
                drawRuler(position, step, stepPx, range, c.fg2, c.fg3, c.accent, c.lineStrong)
            }
            Box(Modifier.align(Alignment.BottomCenter).size(2.dp, 22.dp).background(c.accent, CockpitShapes.small))
            // Side vignettes: the ruler reads as a drum rolling away at both edges. They fade out
            // towards the top and bottom so the corners keep only the body's inner shadow instead
            // of stacking two shadows into a dark blot.
            Canvas(Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                val width = VernierEdgeShade.toPx()
                val shade = listOf(Color.Black.copy(alpha = .72f), Color.Black.copy(alpha = .3f), Color.Transparent)
                drawRect(Brush.horizontalGradient(shade, 0f, width), size = Size(width, size.height))
                drawRect(Brush.horizontalGradient(shade.reversed(), size.width - width, size.width),
                    topLeft = Offset(size.width - width, 0f), size = Size(width, size.height))
                val fade = (VernierEdgeFade.toPx() / size.height).coerceIn(0f, .5f)
                drawRect(Brush.verticalGradient(0f to Color.Transparent, fade to Color.Black,
                    1f - fade to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }
        }
        if (help != null) CtHelp(help)
    }
}

@Composable
private fun ResetAction(defaultText: String, enabled: Boolean, title: String, onClick: () -> Unit) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val shown by animateFloatAsState(if (enabled) 1f else 0f, motion.short(), label = "reset label")
    val resetLabel = stringResource(R.string.reset_named_to, title, defaultText)
    val nudge = remember { Animatable(0f) }
    LaunchedEffect(enabled) {
        if (!enabled || motion.reduced) return@LaunchedEffect
        nudge.animateTo(0f, keyframes {
            durationMillis = 600
            -40f at 240 using CockpitMotion.EaseOut
        })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CtText(defaultText, Cockpit.type.dataSmall,
            Modifier.graphicsLayer { alpha = shown }.offset { IntOffset((6 * (1 - shown)).dp.roundToPx(), 0) },
            color = c.fg3)
        Box(
            Modifier.size(48.dp).clip(CockpitShapes.regular)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = resetLabel, onClick = onClick)
                .alpha(if (enabled) 1f else .35f),
            contentAlignment = Alignment.Center,
        ) {
            CtIcon(CockpitIcon.Reset, resetLabel, Modifier.rotate(nudge.value),
                tint = if (enabled) c.accent else c.fg2)
        }
    }
}

private fun DrawScope.drawRuler(
    position: Float, step: Float, stepPx: Float, range: VernierRange,
    major: Color, minor: Color, accent: Color, hatch: Color,
) {
    val cx = size.width / 2
    val h = size.height
    val ci = position / step
    val span = ceil(cx / stepPx) + 2
    val eps = step * 1e-4f
    for (k in floor(ci - span).toLong()..ceil(ci + span).toLong()) {
        val v = k * step
        if ((range.min != null && v < range.min - eps) || (range.max != null && v > range.max + eps)) continue
        val x = cx + (k - ci) * stepPx
        val isMajor = Math.floorMod(k, 5L) == 0L
        val t = abs(x - cx) / cx
        val alpha = max(0f, 1f - t * t * .95f)
        val len = (if (isMajor) 16 else 8).dp.toPx()
        val w = (if (isMajor) 2 else 1).dp.toPx()
        drawRect(if (isMajor) major else minor, Offset(x - w / 2, h - len), Size(w, len), alpha = alpha)
    }
    listOf(range.min to -1, range.max to 1).forEach { (bound, dir) ->
        if (bound == null) return@forEach
        val xb = cx + (bound / step - ci) * stepPx
        if (xb < -4.dp.toPx() - size.width || xb > size.width * 2) return@forEach
        // No accent stop bar (maintainer request): the hatched dead zone marks the bound.
        val gap = 8.dp.toPx()
        val left = if (dir < 0) 0f else xb + gap
        val right = if (dir < 0) xb - gap else size.width
        if (right <= left) return@forEach
        clipRect(left, 0f, right, h) {
            val spacing = 7.dp.toPx()
            var x = -h
            while (x < size.width + h) {
                drawLine(hatch, Offset(x, h), Offset(x + h, 0f), 1.dp.toPx(), alpha = .55f)
                x += spacing
            }
        }
    }
}

/** Width of each side vignette over the ruler. */
private val VernierEdgeShade = 28.dp
private val VernierEdgeFade = 14.dp

/** Join a numeric value to its unit; retain locale grouping spaces between digits. */
private fun compactVernierUnits(text: String): String = text.replace(VernierUnitGap, "")

private val VernierUnitGap = Regex("(?<=\\d)[\\p{Zs}\\t]+(?=[\\p{L}°%µμ])")
