package ds.cooltool.overlay

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.AudioAttributes
import android.media.AudioPlaybackCaptureConfiguration
import android.media.projection.MediaProjection
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.SystemClock
import ds.cooltool.access.runtime.MicrophoneAccess
import ds.cooltool.metrics.EqualizerFrame
import ds.cooltool.metrics.EqualizerSource
import ds.cooltool.metrics.EqualizerState
import ds.cooltool.metrics.microphonePower
import ds.cooltool.metrics.visualizerPower
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** A single service-owned session. Cancellation always releases native capture. */
internal class EqualizerCapture(private val context: Context) {
    private fun permitted() = MicrophoneAccess.check(context).granted

    /** [fftSize] applies to the microphone; [intervalMillis] to both sources. */
    suspend fun run(source: EqualizerSource, fftSize: Int, intervalMillis: Long,
        projection: MediaProjection? = null, publish: (EqualizerFrame) -> Unit) =
        withContext(Dispatchers.Default) {
        try {
            if (!permitted()) throw SecurityException()
            if (source == EqualizerSource.Playback) playback(intervalMillis, publish)
            else pcm(source, fftSize, intervalMillis, projection, publish)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            publish(EqualizerFrame(source, EqualizerState.PermissionRequired, problem = ds.cooltool.metrics.ProblemKind.AudioPermissionRequired()))
        } catch (_: UnsupportedOperationException) {
            publish(EqualizerFrame(source, EqualizerState.Unavailable, problem = ds.cooltool.metrics.ProblemKind.AudioVisualizationUnsupported()))
        } catch (_: IllegalStateException) {
            publish(EqualizerFrame(source, EqualizerState.Unavailable, problem = ds.cooltool.metrics.ProblemKind.AudioCaptureUnavailable()))
        } catch (_: IllegalArgumentException) {
            publish(EqualizerFrame(source, EqualizerState.Unavailable, problem = ds.cooltool.metrics.ProblemKind.AudioConfigurationUnsupported()))
        } catch (_: RuntimeException) {
            publish(EqualizerFrame(source, EqualizerState.Unavailable, problem = ds.cooltool.metrics.ProblemKind.AudioCaptureFailed()))
        }
    }

    private suspend fun playback(intervalMillis: Long, publish: (EqualizerFrame) -> Unit) {
        var effect: Visualizer? = null
        try {
            effect = Visualizer(0)
            check(effect.setEnabled(false) == Visualizer.SUCCESS)
            val size = playbackFftSize() ?: throw UnsupportedOperationException()
            check(effect.setCaptureSize(size) == Visualizer.SUCCESS)
            val fft = ByteArray(effect.captureSize)
            // Optional level support must never disable a working spectrum backend.
            val levelsSupported = try {
                effect.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS
            } catch (_: RuntimeException) { false }
            val measurement = Visualizer.MeasurementPeakRms()
            check(effect.setEnabled(true) == Visualizer.SUCCESS)
            while (currentCoroutineContext().isActive) {
                if (!permitted()) throw SecurityException()
                val started = SystemClock.elapsedRealtime()
                check(effect.getFft(fft) == Visualizer.SUCCESS)
                val rate = effect.samplingRate / 1000
                check(rate > 0)
                val level = try {
                    if (levelsSupported && effect.getMeasurementPeakRms(measurement) == Visualizer.SUCCESS)
                        ds.cooltool.metrics.visualizerLevel(measurement.mRms, measurement.mPeak) else null
                } catch (_: RuntimeException) { null }
                publish(EqualizerFrame(EqualizerSource.Playback, EqualizerState.Ready, visualizerPower(fft), rate, level = level))
                delay((intervalMillis - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(1))
            }
        } finally {
            // release() also disables the effect; do not let a disable failure skip cleanup.
            effect?.release()
        }
    }

    @Suppress("MissingPermission") // Checked before creation and throughout this session.
    private suspend fun pcm(source: EqualizerSource, fftSize: Int, intervalMillis: Long,
        projection: MediaProjection?, publish: (EqualizerFrame) -> Unit) {
        var recorder: AudioRecord? = null
        try {
            val rate = if (source == EqualizerSource.PlaybackAlt) 48_000 else 44_100
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0)
            val builder = AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minimum, fftSize * 8))
            if (source == EqualizerSource.PlaybackAlt) {
                if (Build.VERSION.SDK_INT < 29) throw UnsupportedOperationException()
                if (projection == null) throw SecurityException()
                builder.setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
            } else builder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder = builder.build()
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val incoming = ShortArray(fftSize * 2)
            val ring = FloatArray(fftSize)
            var cursor = 0
            var total = 0
            var lastFrame = SystemClock.elapsedRealtime()
            var lastInput = lastFrame
            while (currentCoroutineContext().isActive) {
                if (!permitted()) throw SecurityException()
                // Nonblocking reads keep Stop/changes independent of a stalled input driver.
                val read = recorder.read(incoming, 0, incoming.size, AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                for (i in 0 until read) {
                    ring[cursor] = incoming[i] / 32768f
                    cursor = (cursor + 1) % ring.size
                }
                total = (total + read).coerceAtMost(ring.size)
                val now = SystemClock.elapsedRealtime()
                if (read > 0) lastInput = now
                check(now - lastInput < 3_000) { "No audio data" }
                if (now - lastFrame >= intervalMillis && total == ring.size) {
                    val silenced = source == EqualizerSource.Microphone && Build.VERSION.SDK_INT >= 29 &&
                        recorder.activeRecordingConfiguration?.isClientSilenced == true
                    if (silenced) {
                        publish(EqualizerFrame(source, EqualizerState.Unavailable,
                            problem = ds.cooltool.metrics.ProblemKind.MicrophoneSilenced()))
                        total = 0 // Never reuse pre-silencing samples on recovery.
                    } else {
                        val pcm = FloatArray(ring.size) { ring[(cursor + it) % ring.size] }
                        publish(EqualizerFrame(source, EqualizerState.Ready,
                            microphonePower(pcm), recorder.sampleRate, level = ds.cooltool.metrics.audioLevel(pcm)))
                    }
                    lastFrame = now
                }
                delay(minOf(10L, intervalMillis / 2).coerceAtLeast(1))
            }
        } finally {
            recorder?.release()
        }
    }
}
