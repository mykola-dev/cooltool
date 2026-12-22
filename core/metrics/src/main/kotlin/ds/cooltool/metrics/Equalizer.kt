package ds.cooltool.metrics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

const val DEFAULT_EQUALIZER_COLOR = 0x00D4C8
const val EQUALIZER_INTERVAL_MILLIS = 100L
const val EQUALIZER_FFT_SIZE = 2048

/** Microphone FFT sizes (frequency resolution); Playback's Visualizer is limited to 1024 by Android. */
val EqualizerFftSizes = listOf(2048, 4096, 8192)
/** Update interval detents; 16 ms is about one display frame. */
val EqualizerIntervals = listOf(16, 20, 25, 33, 40, 50, 60, 75, 90, 100, 125, 150, 175, 200, 225, 250)
/** Display bounds; FFT resolution still depends on the source and capture size. */
const val EqualizerLowHz = 20
const val EqualizerHighHz = 20_000
const val EqualizerSlopeTenthsDb = 30
val EqualizerFrequencyStops = listOf(20, 25, 31, 40, 50, 63, 80, 100, 125, 160, 200,
    250, 315, 400, 500, 630, 800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000,
    6300, 8000, 10_000, 12_500, 16_000, 20_000)

enum class EqualizerSource(val title: String) { Playback("Playback"), Microphone("Mic"), PlaybackAlt("Playback Alt") }
enum class EqualizerState { Off, Waiting, Ready, PermissionRequired, Unavailable }

/** Latest frame only; power bins run from DC to Nyquist. No retained audio/history. */
data class EqualizerFrame(
    val source: EqualizerSource = EqualizerSource.Playback,
    val state: EqualizerState = EqualizerState.Off,
    val power: List<Float> = emptyList(),
    val sampleRateHz: Int = 0,
    /** Why there is no spectrum, for the Chart page. */
    val problem: Problem? = null,
    /** Digital full-scale amplitude when the backend exposes level measurements. */
    val level: AudioLevel? = null,
)

enum class AudioLevelMode { RMS, Peak }

data class AudioLevel(val rms: Float, val peak: Float) {
    init { require(rms.isFinite() && peak.isFinite() && rms >= 0f && peak >= 0f) }
}

/** Android Visualizer reports millibels relative to full scale; a mixed session can exceed it. */
fun visualizerLevel(rmsMillibels: Int, peakMillibels: Int): AudioLevel? {
    fun amplitude(millibels: Int) = 10.0.pow(millibels / 2000.0).toFloat()
    val rms = amplitude(rmsMillibels)
    val peak = amplitude(peakMillibels)
    return if (rms.isFinite() && peak.isFinite()) AudioLevel(rms, peak) else null
}

/** Unwindowed PCM amplitude. Silence is a measured zero; absent capture never is. */
fun audioLevel(pcm: FloatArray): AudioLevel {
    require(pcm.isNotEmpty() && pcm.all { it.isFinite() && it in -1f..1f })
    var squares = 0.0
    var peak = 0f
    pcm.forEach { value -> squares += value.toDouble() * value; peak = maxOf(peak, kotlin.math.abs(value)) }
    return AudioLevel(kotlin.math.sqrt(squares / pcm.size).toFloat(), peak)
}

/** Immediate attack and linear full-scale release; reset on capture/backend/mode changes. */
class AudioLevelDecay {
    private var previous = 0f
    private var at: Long? = null
    fun reset() { previous = 0f; at = null }
    fun update(value: Float, now: Long, decayMillis: Int): Float {
        val elapsed = at?.let { (now - it).coerceAtLeast(0) } ?: 0L
        previous = if (decayMillis == 0 || at == null) value else maxOf(value, previous - elapsed.toFloat() / decayMillis)
        at = now
        return previous.coerceAtLeast(0f)
    }
}

/** The quietest level shown: the 16-bit noise floor. Digital silence reads as this. */
const val AudioSilenceDbfs = -96.0

/** dBFS of a linear [amplitude] (1 = full scale). */
fun amplitudeDbfs(amplitude: Double): Double =
    if (amplitude <= 0) AudioSilenceDbfs else maxOf(AudioSilenceDbfs, 20 * kotlin.math.log10(amplitude))

/** Android Visualizer's packed signed 8-bit complex FFT, including DC/Nyquist. */
fun visualizerPower(fft: ByteArray): List<Float> {
    require(fft.size >= 2 && fft.size.countOneBits() == 1)
    val result = MutableList(fft.size / 2 + 1) { 0f }
    result[0] = (fft[0].toInt() / 128f).let { it * it }
    result[result.lastIndex] = (fft[1].toInt() / 128f).let { it * it }
    for (k in 1 until result.lastIndex) {
        val real = fft[2 * k].toInt() / 128f
        val imaginary = fft[2 * k + 1].toInt() / 128f
        result[k] = real * real + imaginary * imaginary
    }
    return result
}

/** Hann-windowed radix-2 FFT; PCM full scale is 1.0. No Android dependency. */
fun microphonePower(pcm: FloatArray): List<Float> {
    val n = pcm.size
    require(n >= 4 && n.countOneBits() == 1 && n <= 8192)
    val real = DoubleArray(n)
    val imaginary = DoubleArray(n)
    var windowSum = 0.0
    for (i in pcm.indices) {
        val window = .5 - .5 * cos(2 * PI * i / (n - 1))
        windowSum += window
        real[i] = (pcm[i].takeIf { it.isFinite() } ?: 0f) * window
    }
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
        j = j xor bit
        if (i < j) { val value = real[i]; real[i] = real[j]; real[j] = value }
    }
    var length = 2
    while (length <= n) {
        for (start in 0 until n step length) {
            for (offset in 0 until length / 2) {
                val angle = -2 * PI * offset / length
                val a = start + offset
                val b = a + length / 2
                val r = real[b] * cos(angle) - imaginary[b] * sin(angle)
                val im = real[b] * sin(angle) + imaginary[b] * cos(angle)
                real[b] = real[a] - r; imaginary[b] = imaginary[a] - im
                real[a] += r; imaginary[a] += im
            }
        }
        length *= 2
    }
    return (0..n / 2).map { k ->
        val scale = (if (k == 0 || k == n / 2) 1.0 else 2.0) / windowSum
        ((real[k] * real[k] + imaginary[k] * imaginary[k]) * scale * scale).toFloat()
    }
}

/**
 * Logarithmic bands within the selected bounds (clamped to Nyquist), bass left.
 * Positive display tilt adds slope * log2(f / 1000) dB to each FFT bin before peak grouping.
 * This only weights the display, never the captured audio.
 * The display floor is -60 dBFS for playback and -80 dBFS for the microphone, whose per-bin
 * power of ordinary room sound is much lower than a playback mix.
 */
fun spectrumBars(
    frame: EqualizerFrame, count: Int, minimumHz: Int = EqualizerLowHz,
    maximumHz: Int = EqualizerHighHz, slopeTenthsDb: Int = EqualizerSlopeTenthsDb,
): List<Float> {
    require(minimumHz in EqualizerLowHz until maximumHz && maximumHz <= EqualizerHighHz)
    require(slopeTenthsDb in 0..45)
    if (frame.state != EqualizerState.Ready || frame.sampleRateHz <= 0 || frame.power.size < 2 || count <= 0)
        return emptyList()
    val bands = count.coerceAtMost(512)
    val maximum = minOf(maximumHz.toDouble(), frame.sampleRateHz / 2.0)
    if (maximum <= minimumHz) return emptyList()
    val minimum = minimumHz.toDouble()
    val floor = if (frame.source == EqualizerSource.Microphone) 80.0 else 60.0
    val scale = (frame.power.size - 1) / (frame.sampleRateHz / 2.0)
    return (0 until bands).map { index ->
        val low = minimum * (maximum / minimum).pow(index.toDouble() / bands)
        val high = minimum * (maximum / minimum).pow((index + 1.0) / bands)
        val first = (low * scale).toInt().coerceIn(1, frame.power.lastIndex)
        val last = (high * scale).toInt().coerceIn(first, frame.power.lastIndex)
        var peak = 0f
        for (bin in first..last) {
            val power = frame.power[bin]
            if (power.isFinite() && power > 0f) {
                val frequency = bin / scale
                val tiltDb = slopeTenthsDb / 10.0 * log2(frequency / 1000.0)
                val weighted = (power * 10.0.pow(tiltDb / 10.0)).toFloat()
                if (weighted > peak) peak = weighted
            }
        }
        if (peak <= 0f) 0f else ((10 * log10(peak.toDouble()) + floor) / floor).toFloat().coerceIn(0f, 1f)
    }
}
