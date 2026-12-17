package ds.cooltool

import android.app.Instrumentation
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import ds.cooltool.metrics.ChartLane
import ds.cooltool.metrics.ChartSource
import ds.cooltool.metrics.hasEqualizer
import ds.cooltool.metrics.EqualizerFrame
import ds.cooltool.metrics.EqualizerSource
import ds.cooltool.metrics.EqualizerState
import ds.cooltool.overlay.PanelState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlin.math.PI
import kotlin.math.sin

/** Test APK only. Ordinary UID, synthetic playback; no audio or live readings persisted. */
object EqualizerProbe {
    fun run(instrumentation: Instrumentation, denied: Boolean): Bundle = runBlocking {
        val result = Bundle()
        val graph = instrumentation.targetContext.applicationContext as CoolToolApplication
        val saved = graph.profileStore.profiles.first().active
        var tone: AudioTrack? = null
        fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)
        suspend fun select(source: EqualizerSource, equalizer: Boolean = true) {
            withTimeout(5_000) { graph.appearanceEditor.state.first { it.saved != null } }
            onMain {
                graph.appearanceEditor.begin()
                val style = graph.appearanceEditor.state.value.effective
                graph.appearanceEditor.change(style.copy(charts = if (equalizer) listOf(ChartLane(ChartSource.Equalizer)) else emptyList(), equalizerSource = source))
            }
            check(withTimeoutOrNull(5_000) {
                graph.panelAppearance.first { it.hasEqualizer == equalizer && it.equalizerSource == source }
            } != null) { "Source did not reach appearance: $source; previous results: $result" }
        }
        suspend fun frame(source: EqualizerSource): EqualizerFrame = withTimeout(10_000) {
            graph.panelControl.equalizer.first { it.source == source && it.state in setOf(
                EqualizerState.Ready, EqualizerState.PermissionRequired, EqualizerState.Unavailable) }
        }
        try {
            onMain { graph.panelControl.stop() }
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Off } }
            select(EqualizerSource.Playback)
            instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            onMain { graph.panelControl.start() }
            withTimeout(10_000) { graph.panelControl.state.first { it == PanelState.Attached } }
            if (denied) {
                check(frame(EqualizerSource.Playback).state == EqualizerState.PermissionRequired)
                result.putString("permission", "denied capture stays permission-required")
            } else {
                tone = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(44_100)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(44_100 * 2).build()
                val pcm = ShortArray(44_100) { (8_000 * sin(2 * PI * 1_000 * it / 44_100)).toInt().toShort() }
                check(tone.write(pcm, 0, pcm.size) == pcm.size)
                check(tone.setLoopPoints(0, pcm.size, -1) == AudioTrack.SUCCESS)
                tone.setVolume(1f)
                tone.play()
                delay(500)
                val playback = frame(EqualizerSource.Playback)
                result.putString("playback", "${playback.state}; ${playback.problem?.kind?.name.orEmpty()}")
                if (playback.state == EqualizerState.Ready) {
                    val nativeSize = requireNotNull(ds.cooltool.overlay.playbackFftSize())
                    check(playback.power.size == nativeSize / 2 + 1) { "Playback FFT differs from displayed capability" }
                    result.putInt("playbackFftSize", nativeSize)
                    val signal = withTimeoutOrNull(3_000) { graph.panelControl.equalizer.first {
                        it.source == EqualizerSource.Playback && it.power.any { power -> power > 0f }
                    } }
                    check(tone.playbackHeadPosition > 0) { "Synthetic playback did not advance" }
                    check(signal == null || signal.power.all { it.isFinite() && it >= 0f })
                    result.putString("playbackSignal", if (signal != null) "nonzero finite FFT from synthetic media playback"
                        else "capture ready but FFT stayed silent during synthetic playback")
                }
                select(EqualizerSource.Microphone)
                val mic = frame(EqualizerSource.Microphone)
                check(mic.state == EqualizerState.Ready) { "Microphone failed: ${mic.problem?.kind}" }
                check(mic.power.all { it.isFinite() && it >= 0f })
                result.putString("microphone", "ready with finite FFT")
                // Home must retain an eligible user-started microphone service.
                instrumentation.targetContext.startActivity(Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                delay(500)
                check(graph.panelControl.equalizer.value.state == EqualizerState.Ready)
                result.putString("home", "microphone remains ready with activity in background")
                select(EqualizerSource.Playback)
                check(frame(EqualizerSource.Playback).source == EqualizerSource.Playback)
                select(EqualizerSource.Playback, equalizer = false)
                withTimeout(5_000) { graph.panelControl.equalizer.first { it.state == EqualizerState.Off } }
                delay(150)
                check(graph.panelControl.equalizer.value.state == EqualizerState.Off)
                result.putString("switch", "microphone/playback/history switched; obsolete frame cleared")
            }
            onMain { graph.panelControl.stop() }
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Off } }
            check(graph.panelControl.equalizer.value.state == EqualizerState.Off)
            result.putString("stop", "panel stopped, audio frame cleared")
        } finally {
            tone?.release()
            onMain { graph.panelControl.stop() }
            onMain {
                graph.appearanceEditor.begin()
                graph.appearanceEditor.change(saved.content.appearance)
            }
            withTimeout(5_000) { graph.appearanceEditor.state.first { it.saved == saved.content.appearance && !it.saving } }
        }
        result
    }
}
