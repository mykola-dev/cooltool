package ds.cooltool.cockpit.component.vernier

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/** Inclusive bounds; a null end is open (the scale continues without a stop). */
data class VernierRange(val min: Float? = null, val max: Float? = null) {
    init { require(min == null || max == null || min <= max) { "min > max" } }

    fun clamp(value: Float): Float {
        var v = value
        if (min != null && v < min) v = min
        if (max != null && v > max) v = max
        return v
    }

    fun outside(value: Float) = (min != null && value < min) || (max != null && value > max)
}

/**
 * Pure motion model of the Vernier (horizontal ruler wheel) from the Cockpit mockup:
 * drag moves the scale under a fixed needle, damped ×0.3 beyond a bound, release
 * either snaps, springs back from a bound or flings with friction 0.997 per ms (twice the glide of the mockup's 0.994).
 * Time is injected so the model is testable on the JVM.
 */
class VernierPhysics(
    val range: VernierRange,
    val step: Float,
    initial: Float,
) {
    init { require(step > 0f) { "step must be positive" } }

    /** Continuous scale position in value units. */
    var position: Float = range.clamp(initial)
        private set

    /** Velocity in value units per millisecond (exponential moving average). */
    var velocity: Float = 0f
        private set

    private val decimals: Int = decimalsOf(step)

    /** Quantized, in-range value at the current position. */
    val value: Float get() = quantize(range.clamp(position))

    fun quantize(raw: Float): Float {
        val index = (raw / step).toDouble().let { kotlin.math.round(it) }
        val scaled = 10.0.pow(decimals)
        return ((index * step * scaled).roundToLong() / scaled).toFloat()
    }

    /** Sets the position from outside (e.g. a new stored value); stops motion. */
    fun jumpTo(value: Float) {
        position = range.clamp(value)
        velocity = 0f
    }

    fun startDrag() { velocity = 0f }

    /**
     * Applies a pointer movement of [dxPx] (positive = finger to the right, which moves
     * the scale right and therefore lowers the value) over [dtMillis].
     */
    fun drag(dxPx: Float, dtMillis: Float, pxPerStep: Float) {
        var dv = -dxPx / pxPerStep * step
        val min = range.min
        val max = range.max
        if ((min != null && position <= min && dv < 0) || (max != null && position >= max && dv > 0)) dv *= RUBBER
        position += dv
        velocity = 0.7f * (dv / dtMillis.coerceAtLeast(1f)) + 0.3f * velocity
    }

    /** What the view should do when the finger lifts. */
    sealed interface Release {
        /** Animate to [target] (snap or spring back); [hitBound] asks for the limit shake. */
        data class SettleTo(val target: Float, val hitBound: Boolean) : Release
        /** Continue with [fling] frames, starting at the current velocity. */
        data object Fling : Release
    }

    fun release(reducedMotion: Boolean): Release {
        if (range.outside(position)) return Release.SettleTo(range.clamp(position), hitBound = true)
        if (reducedMotion || abs(velocity) < FLING_START * step) {
            return Release.SettleTo(range.clamp(quantize(position)), hitBound = false)
        }
        return Release.Fling
    }

    /** Result of one fling frame. */
    sealed interface FlingFrame {
        data object Running : FlingFrame
        data class Stopped(val target: Float, val hitBound: Boolean) : FlingFrame
    }

    fun fling(dtMillis: Float): FlingFrame {
        position += velocity * dtMillis
        velocity *= FRICTION.pow(dtMillis)
        if (range.outside(position)) {
            position = range.clamp(position)
            velocity = 0f
            return FlingFrame.Stopped(position, hitBound = true)
        }
        if (abs(velocity) < FLING_STOP * step) {
            velocity = 0f
            return FlingFrame.Stopped(range.clamp(quantize(position)), hitBound = false)
        }
        return FlingFrame.Running
    }

    /** Moves the position during a settle animation (no velocity). */
    fun setAnimatedPosition(value: Float) {
        position = value
        velocity = 0f
    }

    companion object {
        const val RUBBER = .3f
        const val FRICTION = .997f
        /** Per-millisecond velocities, in steps. */
        const val FLING_START = .02f
        const val FLING_STOP = .004f

        fun decimalsOf(step: Float): Int {
            val text = step.toBigDecimal().stripTrailingZeros().toPlainString()
            val dot = text.indexOf('.')
            return if (dot < 0) 0 else text.length - dot - 1
        }
    }
}
