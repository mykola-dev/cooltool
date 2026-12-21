package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioMetricSourceTest {
    @Test fun sourceUsesSharedFramesAndNeverInventsMissingLevels() = runTest {
        val frames = MutableStateFlow(EqualizerFrame(source = EqualizerSource.Microphone))
        val style = MutableStateFlow(PanelAppearance(equalizerSource = EqualizerSource.Microphone, audioLevelDecayMillis = 0))
        val source = AudioMetricSource(frames, style, MonotonicClock { testScheduler.currentTime })
        var latest = MetricSample()
        backgroundScope.launch { source.frames(MutableStateFlow(SourceRequest())).collect { latest = it.getValue(PanelMetric.Audio) } }
        runCurrent()
        // No capture session is an explicit Off state, never an endless wait.
        assertEquals(SampleState.Unavailable, latest.state)
        assertEquals(Brief.Off, latest.brief)
        assertEquals(ProblemKind.AudioNeedsPanel, latest.problem?.kind)
        assertNull(latest.value)
        frames.value = EqualizerFrame(EqualizerSource.Microphone, EqualizerState.Waiting)
        runCurrent()
        assertEquals(SampleState.Waiting, latest.state)
        frames.value = EqualizerFrame(EqualizerSource.Microphone, EqualizerState.Ready, level = AudioLevel(.25f, .75f))
        runCurrent()
        assertEquals(MetricValue.Number(25.0), latest.value)
        style.value = style.value.copy(audioLevelMode = AudioLevelMode.Peak)
        runCurrent()
        assertEquals(MetricValue.Number(75.0), latest.value)
        frames.value = frames.value.copy(level = null)
        runCurrent()
        assertEquals(SampleState.Unavailable, latest.state)
        assertNull(latest.value)
        frames.value = frames.value.copy(state = EqualizerState.PermissionRequired)
        runCurrent()
        assertEquals(SampleState.PermissionRequired, latest.state)
        assertNull(latest.value)
        style.value = style.value.copy(equalizerSource = EqualizerSource.Playback)
        runCurrent()
        assertEquals(SampleState.Waiting, latest.state)
    }
}
