package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.flow.*

/** Reads the service's existing capture stream; never opens another microphone or playback session. */
class AudioMetricSource(private val frames: StateFlow<EqualizerFrame>, private val appearance: Flow<PanelAppearance>,
    private val clock: MonotonicClock) : MetricSource {
    override val metrics = setOf(PanelMetric.Audio)
    override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> = flow {
        val decay = AudioLevelDecay()
        var identity: Pair<EqualizerSource, AudioLevelMode>? = null
        emitAll(combine(frames, appearance.map { Triple(it.equalizerSource, it.audioLevelMode, it.audioLevelDecayMillis) }.distinctUntilChanged()) { frame, settings ->
            val key = settings.first to settings.second
            if (identity != key) { identity = key; decay.reset() }
            val now = clock.millis()
            val level = frame.level
            val sample = when {
                // No capture session: the panel is stopped, hidden or does not show Audio.
                frame.state == EqualizerState.Off -> MetricSample.unavailable(Problem(ProblemKind.AudioNeedsPanel), Brief.Off)
                frame.source != settings.first || frame.state == EqualizerState.Waiting -> MetricSample()
                frame.state == EqualizerState.PermissionRequired -> MetricSample(state = SampleState.PermissionRequired,
                    missingAccess = ds.cooltool.access.Access.Microphone.takeIf { frame.problem?.kind == ProblemKind.AudioPermissionRequired },
                    problem = frame.problem, reason = frame.problem?.english, brief = Brief.Permission)
                frame.state != EqualizerState.Ready -> frame.problem?.let { MetricSample.unavailable(it, Brief.Unsupported) }
                    ?: MetricSample.unavailable("Audio capture unavailable", Brief.Unsupported)
                level == null -> MetricSample.unavailable("This backend does not expose level measurements", Brief.Unsupported)
                else -> MetricSample.number(100.0 * decay.update(
                    if (settings.second == AudioLevelMode.RMS) level.rms else level.peak, now, settings.third), now)
            }
            if (sample.state != SampleState.Ready) decay.reset()
            mapOf(PanelMetric.Audio to sample)
        })
    }
}
