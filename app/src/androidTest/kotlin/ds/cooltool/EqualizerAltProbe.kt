package ds.cooltool

import android.app.Instrumentation
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import ds.cooltool.metrics.*
import ds.cooltool.overlay.PanelState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.math.PI
import kotlin.math.sin

/** Test APK only: actual user consent must be completed through the visible system dialog. */
object EqualizerAltProbe {
    fun run(test: Instrumentation): Bundle = runBlocking {
        val graph = test.targetContext.applicationContext as CoolToolApplication
        val original = graph.profileStore.profiles.first().active.content.appearance
        fun main(action: () -> Unit) = test.runOnMainSync(action)
        suspend fun change(transform: (PanelAppearance) -> PanelAppearance) {
            withTimeout(5_000) { graph.appearanceEditor.state.first { it.saved != null } }
            main {
                graph.appearanceEditor.begin()
                graph.appearanceEditor.change(transform(graph.appearanceEditor.state.value.effective))
            }
            withTimeout(5_000) { graph.appearanceEditor.state.first { !it.saving && it.draft == it.saved } }
        }
        var tone: AudioTrack? = null
        try {
            change { it.copy(charts = listOf(ChartLane(ChartSource.Equalizer)), equalizerSource = EqualizerSource.PlaybackAlt, equalizerPlaybackFftSize = 4096) }
            test.startActivitySync(Intent(test.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(90_000) { graph.panelControl.projectionActive.first { it } }
            tone = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(48_000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(96_000).build()
            val pcm = ShortArray(48_000) { (10_000 * sin(2 * PI * 1500 * it / 48_000)).toInt().toShort() }
            check(tone.write(pcm, 0, pcm.size) == pcm.size)
            check(tone.setLoopPoints(0, pcm.size, -1) == AudioTrack.SUCCESS)
            tone.play()
            for (size in listOf(4096, 2048, 8192)) {
                change { it.copy(equalizerPlaybackFftSize = size) }
                val frame = withTimeout(10_000) { graph.panelControl.equalizer.first {
                    it.source == EqualizerSource.PlaybackAlt && it.state == EqualizerState.Ready &&
                        it.power.size == size / 2 + 1 && it.power.any { bin -> bin > .001f }
                } }
                val peak = frame.power.indices.maxBy { frame.power[it] }
                val frequency = peak * frame.sampleRateHz.toDouble() / size
                check(kotlin.math.abs(frequency - 1500) < frame.sampleRateHz.toDouble() / size * 2)
            }
            test.targetContext.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(400)
            check(graph.panelControl.projectionActive.value)
            check(graph.panelControl.equalizer.value.state == EqualizerState.Ready)
            change { it.copy(equalizerSource = EqualizerSource.Playback) }
            withTimeout(5_000) { graph.panelControl.projectionActive.first { !it } }
            change { it.copy(equalizerSource = EqualizerSource.PlaybackAlt) }
            withTimeout(5_000) { graph.panelControl.equalizer.first {
                it.source == EqualizerSource.PlaybackAlt && it.state == EqualizerState.PermissionRequired
            } }
            test.sendStatus(1, Bundle().apply { putString("phase", "Need second consent to verify active Stop") })
            // This activity already exists: startActivitySync waits for a new instance indefinitely.
            test.targetContext.startActivity(Intent(test.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(90_000) { graph.panelControl.projectionActive.first { it } }
            withTimeout(10_000) { graph.panelControl.equalizer.first {
                it.source == EqualizerSource.PlaybackAlt && it.state == EqualizerState.Ready
            } }
            main { graph.panelControl.stop() }
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Off } }
            check(!graph.panelControl.projectionActive.value)
            Bundle().apply { putString("alt", "2K/4K/8K real PCM tone FFT; Home retained; source exit released consent; reentry needs consent; active Stop released consent") }
        } finally {
            tone?.release()
            main { graph.panelControl.stop() }
            change { original }
        }
    }
}
