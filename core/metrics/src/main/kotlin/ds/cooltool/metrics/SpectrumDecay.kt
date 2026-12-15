package ds.cooltool.metrics

const val DefaultSpectrumDecayMillis = 1000
const val MaxSpectrumDecayMillis = 3000

/**
 * Immediate attack and linear display-height release, independent of capture/redraw cadence.
 * `decayMillis` is the full-height fall time: a half-height bar falls to zero in half that time.
 * The caller owns one instance per spectrum geometry/source/session and supplies monotonic time.
 * This only processes normalized display heights, never FFT power or captured audio.
 */
class SpectrumDecay {
    private var heights = emptyList<Float>()
    private var previousNanos: Long? = null
    private var previousTarget = emptyList<Float>()

    fun update(target: List<Float>, nowNanos: Long, decayMillis: Int): List<Float> {
        require(decayMillis in 0..MaxSpectrumDecayMillis)
        val clean = target.map { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        val previous = previousNanos
        if (clean.isEmpty()) {
            heights = emptyList()
            previousNanos = null
            previousTarget = emptyList()
            return heights
        }
        val next = if (decayMillis == 0 || previous == null || heights.size != clean.size) clean else {
            // A settled envelope needs no frame callbacks. Idle time must not consume the
            // next release before its lower target arrives.
            val anchor = if (heights == previousTarget) nowNanos else previous
            val elapsed = (nowNanos - anchor).coerceAtLeast(0L) / 1_000_000.0
            val fall = (elapsed / decayMillis).toFloat()
            clean.mapIndexed { index, value -> maxOf(value, heights[index] - fall).coerceIn(0f, 1f) }
        }
        previousNanos = if (previous == null) nowNanos else maxOf(previous, nowNanos)
        previousTarget = clean
        heights = next
        return next
    }
}
