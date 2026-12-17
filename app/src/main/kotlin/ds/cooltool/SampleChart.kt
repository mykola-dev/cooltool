package ds.cooltool

import ds.cooltool.metrics.ChartSource
import kotlin.math.floor
import kotlin.math.pow

/**
 * A still, made-up chart for an editor card: never a reading. Fractal value noise (octaves of
 * smoothly interpolated random values) seeded by the source, so each lane keeps its own shape
 * from one draw to the next. Values are 0..1, or -1..1 when [signed].
 */
internal class SampleChart(private val source: ChartSource, private val signed: Boolean) {
    private val seed = when (source) {
        ChartSource.Equalizer -> 7
        is ChartSource.History -> source.metric.storageKey.hashCode()
    }
    /** How fast the shape changes from slot to slot: some sources wander, some jitter. */
    private val frequency = .03f + (seed.mod(5)) * .02f

    /** Slot [index] of [count], newest at the right. */
    fun value(index: Int, count: Int): Float = when {
        source == ChartSource.Equalizer -> {
            // A spectrum: bass on the left, falling towards treble, with a ragged top.
            val x = index / count.coerceAtLeast(1).toFloat()
            ((1 - x).pow(1.4f) * (.45f + fractal(index * .35f) * .7f)).coerceIn(.04f, 1f)
        }
        signed -> ((fractal(index * frequency) - .5f) * 2.2f).coerceIn(-1f, 1f)
        else -> (.12f + fractal(index * frequency) * .8f).coerceIn(.04f, 1f)
    }

    private fun fractal(x: Float): Float {
        var sum = 0f
        var amplitude = .5f
        var scale = 1f
        var norm = 0f
        repeat(4) { octave ->
            sum += amplitude * noise(x * scale, seed + octave * 101)
            norm += amplitude
            amplitude /= 2
            scale *= 2
        }
        return sum / norm
    }

    private fun noise(x: Float, salt: Int): Float {
        val i = floor(x).toInt()
        val f = x - i
        val t = f * f * (3 - 2 * f)
        return hash(i, salt) * (1 - t) + hash(i + 1, salt) * t
    }

    private fun hash(i: Int, salt: Int): Float {
        var h = i * 374761393 + salt * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h.toLong() and 0xFFFFFFFFL) / 4294967295f
    }
}
