package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CpuMethodSourceTest {
    private class Source(private val metric: PanelMetric) : MetricSource {
        override val metrics = setOf(metric)
        var starts = 0
        var stops = 0
        val requests = mutableListOf<SourceRequest>()
        var unavailable = false
        override fun frames(request: StateFlow<SourceRequest>) = flow {
            starts++
            try {
                request.collect { options ->
                    requests += options
                    val sample = if (unavailable) MetricSample.unavailable("Selected source absent", Brief.IoError)
                        else MetricSample.number(if (metric == PanelMetric.CpuFrequency) 1600.0 else 2.0, 0)
                    emit(mapOf(metric to sample.copy(
                        cpuMethod = options.cpuMethod.takeIf { metric == PanelMetric.CpuSystem },
                        cpuPolicy = options.cpuPolicy.takeIf { metric == PanelMetric.CpuFrequency },
                        cpuReference = if (metric == PanelMetric.CpuFrequency) 2000.0 else 8.0,
                    )))
                }
            } finally { stops++ }
        }
    }

    @Test fun usageAndFrequencyAcquireIndependently() = runTest {
        val system = Source(PanelMetric.CpuSystem)
        val frequency = Source(PanelMetric.CpuFrequency)
        val source = CpuMethodSource(system, frequency)
        val request = MutableStateFlow(SourceRequest(
            mapOf(PanelMetric.CpuSystem to 1000, PanelMetric.CpuFrequency to 5000), cpuMethod = CpuMethod.LoadAverage,
        ))
        val frames = mutableListOf<Map<PanelMetric, MetricSample>>()
        val job = backgroundScope.launch { source.frames(request).collect { frames += it } }
        runCurrent()
        assertEquals(1, system.starts)
        assertEquals(1, frequency.starts)
        assertEquals(5000L, frequency.requests.last().intervalMillis)
        assertEquals(MetricValue.Number(1600.0), frames.last()[PanelMetric.CpuFrequency]?.value)
        assertEquals(MetricValue.Number(25.0), frames.last()[PanelMetric.CpuSystem]?.value)
        assertNull(frames.last()[PanelMetric.CpuSystem]?.cpuPolicy)
        request.value = request.value.copy(cpuShowRaw = true)
        runCurrent()
        assertTrue(frames.last().getValue(PanelMetric.CpuSystem).cpuShowRaw)
        assertEquals(2.0, frames.last().getValue(PanelMetric.CpuSystem).cpuRawValue!!, 0.0)
        request.value = request.value.copy(intervals = mapOf(PanelMetric.CpuSystem to 15_000))
        runCurrent()
        assertEquals(1, frequency.stops)
        request.value = request.value.copy(intervals = emptyMap())
        runCurrent()
        assertEquals(1, system.stops)
        assertFalse(frames.last().containsKey(PanelMetric.CpuSystem))
        job.cancel()
    }

    @Test fun idleWrapperHasNoAcquisitionAndStandaloneFrequencyDoesNotStartCpu() = runTest {
        val system = Source(PanelMetric.CpuSystem)
        val frequency = Source(PanelMetric.CpuFrequency)
        val request = MutableStateFlow(SourceRequest())
        val frames = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { CpuMethodSource(system, frequency).frames(request).collect { frames += it } }
        runCurrent()
        assertEquals(0, system.starts + frequency.starts)
        request.value = request.value.copy(intervals = mapOf(PanelMetric.CpuFrequency to 5000))
        runCurrent()
        assertEquals(0, system.starts)
        assertEquals(1, frequency.starts)
        assertFalse(frames.last().containsKey(PanelMetric.CpuSystem))
    }
}
