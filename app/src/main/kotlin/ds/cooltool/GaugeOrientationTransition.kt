package ds.cooltool

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import ds.cooltool.designsystem.constructorCard
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import androidx.compose.ui.unit.IntSize
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.metrics.PanelMetric

/** How long one card flies and turns. */
private const val FlightMillis = 420
/** The whole wave of card starts fits in this span, however many cards there are. */
private const val WaveMillis = 200
/** How long the area takes to open before the cards fly, or to close after they land. */
private const val AreaMillis = 280
/** Both editors stay composed this long: the latest card lands by then. */
private const val HoldMillis = AreaMillis * 3 / 5 + WaveMillis + FlightMillis + 40

/**
 * The choreography of one orientation change. The area's future height comes from the lookahead
 * pass ([SizeTransform]): a growing area opens first and the cards fly into it; a shrinking one
 * waits for the cards to land and closes after them.
 */
private class Choreography {
    var growing = false
    fun cardDelay(index: Int, count: Int): Int {
        val step = if (count > 1) minOf(35, WaveMillis / (count - 1)) else 0
        return (if (growing) AreaMillis * 3 / 5 else 0) + index * step
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private class CardFlight(
    val shared: SharedTransitionScope, val visibility: AnimatedVisibilityScope, val choreography: Choreography,
)

private val LocalCardFlight = compositionLocalOf<CardFlight?> { null }

/**
 * Switching gauge orientation swaps the card editors; each card flies from its old place to its new
 * one, turning a quarter on the way (clockwise to horizontal: a bar's bottom becomes its left).
 * The header stays put. Reduced motion switches at once.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun GaugeOrientationTransition(horizontal: Boolean, content: @Composable (horizontal: Boolean) -> Unit) {
    if (Cockpit.motion.reduced) {
        content(horizontal)
        return
    }
    val choreography = remember { Choreography() }
    SharedTransitionLayout {
        AnimatedContent(horizontal, contentAlignment = Alignment.TopStart, label = "gauge orientation",
            transitionSpec = {
                // Near-invisible fades that only hold both editors until every card has landed;
                // the cards fade themselves.
                fadeIn(tween(HoldMillis), initialAlpha = .99f) togetherWith
                    fadeOut(tween(HoldMillis), targetAlpha = .99f) using
                    SizeTransform(clip = false) { initial, target ->
                        choreography.growing = target.height > initial.height
                        if (choreography.growing) keyframes {
                            durationMillis = AreaMillis
                            initial at 0 using FastOutSlowInEasing
                            target at AreaMillis
                        } else {
                            val landed = FlightMillis + WaveMillis
                            keyframes {
                                durationMillis = landed + AreaMillis
                                initial at landed - 80 using FastOutSlowInEasing
                                IntSize(target.width, target.height) at landed + AreaMillis
                            }
                        }
                    }
            }) { shown ->
            CompositionLocalProvider(LocalCardFlight provides CardFlight(this@SharedTransitionLayout, this, choreography)) {
                content(shown)
            }
        }
    }
}

/** The editor header: the same in both editors, so it stays in place instead of fading. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FlightHeader(content: @Composable () -> Unit) {
    val flight = LocalCardFlight.current ?: return content()
    with(flight.shared) {
        Box(Modifier.sharedElement(rememberSharedContentState("gauges header"), flight.visibility)) { content() }
    }
}

/**
 * One gauge card: flies to its new place in a wave ([index] of [count]) and turns a quarter like a
 * paper card, never resized (clockwise to horizontal: a bar's bottom becomes its left). The two
 * orientations' cards are the same rectangle turned, so the old card turned a quarter is exactly
 * the new one; both turn together and the new one fades in over the old one halfway, which only
 * changes the caption's reading direction. [dimmed] is an off sensor's card.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FlightCard(
    metric: PanelMetric, horizontal: Boolean, index: Int, count: Int, dimmed: Boolean, content: @Composable () -> Unit,
) {
    // A lifted copy while dragging is not part of the editor's layout.
    val flight = LocalCardFlight.current?.takeIf { ds.cooltool.designsystem.LocalCardLift.current == ds.cooltool.designsystem.CardLift.None }
        ?: return content()
    val transition = flight.visibility.transition
    // The angle at which this card has the other orientation's shape.
    val turned = if (horizontal) -90f else 90f
    val entering = remember { transition.currentState != EnterExitState.Visible && transition.targetState == EnterExitState.Visible }
    val exiting = transition.targetState == EnterExitState.PostExit
    val angle = remember { Animatable(if (entering) turned else 0f) }
    LaunchedEffect(exiting) {
        val goal = if (exiting) turned else 0f
        if (angle.value == goal) return@LaunchedEffect
        // One frame later the lookahead pass has said whether the area grows, which sets the delay.
        withFrameNanos { }
        angle.animateTo(goal, tween(FlightMillis, flight.choreography.cardDelay(index, count), FastOutSlowInEasing))
    }
    with(flight.shared) {
        // A row lays the card out at its final size at once; a lazy row would otherwise skip
        // the last cards in the first frame, and they could not fly.
        Box(Modifier.skipToLookaheadSize()
            .sharedBounds(rememberSharedContentState("gauge ${metric.storageKey}"), flight.visibility,
                enter = EnterTransition.None, exit = ExitTransition.None,
                boundsTransform = BoundsTransform { _, _ ->
                    tween(FlightMillis, flight.choreography.cardDelay(index, count), FastOutSlowInEasing)
                },
                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                zIndexInOverlay = if (exiting) 0f else 1f)
            .layout { measurable, constraints ->
                // The card keeps its own size; only its centre follows the moving bounds.
                val card = measurable.measure(Constraints())
                val flying = isTransitionActive && constraints.hasFixedWidth && constraints.hasFixedHeight
                val width = if (flying) constraints.maxWidth else card.width
                val height = if (flying) constraints.maxHeight else card.height
                layout(width, height) {
                    card.placeWithLayer((width - card.width) / 2, (height - card.height) / 2) {
                        rotationZ = angle.value
                        // 0 shows the old card, 1 the new one.
                        val turn = abs(angle.value) / 90f
                        val progress = if (exiting) turn else 1f - turn
                        val fade = if (exiting) 1f - smooth(progress, .55f, .75f) else smooth(progress, .25f, .65f)
                        alpha = fade * if (dimmed) .4f else 1f
                    }
                }
            }) {
            Box(Modifier.constructorCard().clip(Cockpit.shapes.regular)) {
                CompositionLocalProvider(ds.cooltool.designsystem.LocalCardSurfaceOutside provides true) { content() }
            }
        }
    }
}

private fun smooth(value: Float, from: Float, to: Float): Float {
    val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}
