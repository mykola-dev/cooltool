package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryMethodSourceTest {
    @Test fun switchingCancelsInFlightReadWithoutFallbackAndCadenceDoesNotRestartIt() = runTest {
        val calls = mutableListOf<MemoryMethod>()
        val request = MutableStateFlow(SourceRequest(mapOf(PanelMetric.MemoryAvailable to 1000)))
        val source = MemoryMethodSource({ method ->
            calls += method
            if (method == MemoryMethod.Android) { delay(10_000); MemoryFrame(100, 1000) } else null
        }, MonotonicClock { testScheduler.currentTime })
        val frames = mutableListOf<Map<PanelMetric, MetricSample>>()
        val job = backgroundScope.launch { source.frames(request).collect { frames += it } }
        runCurrent()
        request.value = request.value.copy(intervals = mapOf(PanelMetric.MemoryAvailable to 2000))
        runCurrent()
        assertEquals(listOf(MemoryMethod.Android), calls)
        request.value = request.value.copy(memoryMethod = MemoryMethod.FreeCached)
        runCurrent()
        assertEquals(listOf(MemoryMethod.Android, MemoryMethod.FreeCached), calls)
        assertTrue(frames.last().values.all { it.state == SampleState.Unavailable &&
            it.memoryMethod == MemoryMethod.FreeCached && it.value == null })
        advanceTimeBy(2000); runCurrent()
        assertEquals(MemoryMethod.FreeCached, calls.last())
        assertEquals(1, calls.count { it == MemoryMethod.Android })
        job.cancel()
        val count = calls.size
        advanceTimeBy(10_000); runCurrent()
        assertEquals(count, calls.size)
    }

    @Test fun sharedAcquisitionPreservesIndependentPublicationRatesAndResetsHistory() = runTest {
        var reads = 0
        val source = MemoryMethodSource({ reads++; MemoryFrame(256 * 1_048_576L, 1024 * 1_048_576L) },
            MonotonicClock { testScheduler.currentTime })
        val unused = object : MetricSource {
            override val metrics = PanelMetric.entries.toSet() - memoryMetrics
            override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> =
                flow { error("Unused source acquired") }
        }
        // RAM usage showing the used part: total − available, from the same acquisition.
        val appearance = MutableStateFlow(PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable),
            amounts = mapOf(PanelMetric.MemoryAvailable to AmountShown.Used)))
        val settings = MutableStateFlow(SamplingSettings(overrides = mapOf(
            PanelMetric.MemoryAvailable to RefreshRate.Custom(1000),
            PanelMetric.MemoryTotal to RefreshRate.Custom(5000))))
        val monitor = CatalogMonitor(listOf(source, unused), appearance, settings,
            MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val frames = mutableListOf<PanelSnapshot>()
        val job = backgroundScope.launch { monitor.panel.collect { frames += it } }
        runCurrent()
        advanceTimeBy(3000); runCurrent()
        assertEquals(4, reads)
        assertEquals(3000L, frames.last().readings[PanelMetric.MemoryAvailable]?.sampledAtMillis)
        // The used part needs the total, so the total is published as often as RAM usage.
        assertEquals(3000L, frames.last().readings[PanelMetric.MemoryTotal]?.sampledAtMillis)
        appearance.value = appearance.value.copy(charts = listOf(ChartLane(ChartSource.History(PanelMetric.MemoryAvailable))))
        runCurrent()
        settings.value = settings.value.copy(memoryMethod = MemoryMethod.FreeCached)
        runCurrent()
        assertTrue(frames.last().readings.values.all { it.memoryMethod == MemoryMethod.FreeCached })
        assertEquals(MetricValue.Number(768.0), frames.last().readings[PanelMetric.MemoryAvailable]?.value)
        assertEquals(listOf(ChartPoint(3000, 768.0)), frames.last().histories.values.singleOrNull().orEmpty())
        job.cancel()
    }
}
