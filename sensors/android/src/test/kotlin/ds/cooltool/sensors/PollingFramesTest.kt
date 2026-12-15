package ds.cooltool.sensors

import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SampleState
import ds.cooltool.metrics.SourceRequest
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PollingFramesTest {
    private val metrics = setOf(PanelMetric.DiskRead, PanelMetric.NetworkRx)
    private val request = MutableStateFlow(SourceRequest(intervals = mapOf(PanelMetric.DiskRead to 500L)))
    private fun ready() = metrics.associateWith { MetricSample.number(1.0, 0) }

    private fun TestScope.frames(
        stopOnUnavailable: Boolean = false,
        stopWhen: (Map<PanelMetric, MetricSample>) -> Boolean = { false },
        read: suspend (SourceRequest, Long) -> Map<PanelMetric, MetricSample>,
    ): Flow<Map<PanelMetric, MetricSample>> = pollingFrames(
        metrics, request, stopOnUnavailable = stopOnUnavailable, stopWhen = stopWhen,
        clock = { testScheduler.currentTime }, context = StandardTestDispatcher(testScheduler), read = read,
    )

    @Test
    fun readsAtTheRequestedInterval() = runTest {
        val times = mutableListOf<Long>()
        frames { _, at -> times += at; ready() }.take(3).toList()
        assertEquals(listOf(0L, 500L, 1_000L), times)
    }

    @Test
    fun failedReadsAreStaleAndBackOffUntilASuccessResetsTheInterval() = runTest {
        val times = mutableListOf<Long>()
        val frames = frames { _, at ->
            times += at
            if (times.size <= 3) throw IOException("busy")
            ready()
        }.take(5).toList()
        assertEquals(listOf(0L, 2_000L, 6_000L, 14_000L, 14_500L), times)
        frames.take(3).forEach { frame ->
            assertEquals(metrics, frame.keys)
            assertTrue(frame.values.all { it.state == SampleState.Stale && it.value == null })
        }
        assertTrue(frames.last().values.all { it.state == SampleState.Ready })
    }

    @Test
    fun backoffIsCappedAtThirtySeconds() = runTest {
        val times = mutableListOf<Long>()
        frames { _, at -> times += at; throw IOException("gone") }.take(7).toList()
        assertEquals(listOf(0L, 2_000L, 6_000L, 14_000L, 30_000L, 60_000L, 90_000L), times)
    }

    @Test
    fun deniedAccessEmitsPermissionRequiredOnceAndStops() = runTest {
        var reads = 0
        val frames = frames { _, _ -> reads++; throw SecurityException("denied") }.toList()
        assertEquals(1, reads)
        assertEquals(1, frames.size)
        assertTrue(frames.single().values.all { it.state == SampleState.PermissionRequired })
    }

    @Test
    fun unavailableSourcesStopOnlyWhenAsked() = runTest {
        val unavailable = metrics.associateWith { MetricSample(SampleState.Unavailable) }
        assertEquals(1, frames(stopOnUnavailable = true) { _, _ -> unavailable }.toList().size)
        assertEquals(3, frames { _, _ -> unavailable }.take(3).toList().size)
    }

    @Test
    fun stopWhenEndsTheFlowAfterEmittingThatFrame() = runTest {
        var reads = 0
        val frames = frames(stopWhen = { reads == 2 }) { _, _ -> reads++; ready() }.toList()
        assertEquals(2, frames.size)
    }

    @Test
    fun cancellationIsNotTurnedIntoAStaleFrame() = runTest {
        val seen = mutableListOf<Map<PanelMetric, MetricSample>>()
        try {
            frames { _, _ -> throw CancellationException("stopped") }.collect { seen += it }
            fail("Cancellation was swallowed")
        } catch (_: CancellationException) {
        }
        assertTrue(seen.isEmpty())
    }
}
