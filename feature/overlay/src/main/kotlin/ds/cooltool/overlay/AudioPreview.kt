package ds.cooltool.overlay

import android.content.Context
import ds.cooltool.access.runtime.MicrophoneAccess
import ds.cooltool.metrics.EqualizerFrame
import ds.cooltool.metrics.EqualizerSource
import ds.cooltool.metrics.EqualizerState
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.ProblemKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Captures audio for a visible app screen (sensor list or Audio page) while the Audio sensor is
 * demanded and the panel service does not own capture, like any other sensor. It never runs in the
 * background, asks for access or starts Playback Alt consent; that needs the panel's projection.
 */
fun PanelControl.captureForApp(
    context: Context, scope: CoroutineScope,
    demanded: Flow<Boolean>, appVisible: Flow<Boolean>, appearance: Flow<PanelAppearance>,
) {
    val app = context.applicationContext
    scope.launch {
        combine(demanded, appVisible, serviceAudio, appearance) { wanted, visible, service, style ->
            if (!wanted || !visible || service || !style.isAudioEnabled) null
            else Triple(style.equalizerSource,
                if (style.equalizerSource == EqualizerSource.PlaybackAlt) style.equalizerPlaybackFftSize else style.equalizerFftSize,
                style.equalizerMillis.toLong())
        }.distinctUntilChanged().collectLatest { session ->
            if (session == null) return@collectLatest
            val (source, fftSize, intervalMillis) = session
            try {
                when {
                    source == EqualizerSource.PlaybackAlt -> reportEqualizer(EqualizerFrame(source,
                        EqualizerState.PermissionRequired, problem = ProblemKind.PlaybackConsentRequired()))
                    !MicrophoneAccess.check(app).granted -> reportEqualizer(EqualizerFrame(source,
                        EqualizerState.PermissionRequired, problem = ProblemKind.AudioPermissionRequired()))
                    else -> {
                        reportEqualizer(EqualizerFrame(source, EqualizerState.Waiting))
                        EqualizerCapture(app).run(source, fftSize, intervalMillis) { frame ->
                            if (!serviceAudio.value) reportEqualizer(frame)
                        }
                    }
                }
            } catch (stopped: kotlinx.coroutines.CancellationException) {
                // Leave no frozen reading behind once the screen stops capturing.
                if (!serviceAudio.value) reportEqualizer(EqualizerFrame())
                throw stopped
            }
        }
    }
}

private val PanelAppearance.isAudioEnabled get() = ds.cooltool.metrics.PanelMetric.Audio !in disabledMetrics
