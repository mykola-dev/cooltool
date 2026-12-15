package ds.cooltool.engine

import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class PanelHistoryTest {
    @Test fun unrelatedFramesReuseHistoryWithoutMutatingOlderSnapshots() {
        val history = PanelHistory()
        val frame = mapOf(metric to MetricSample.number(30.0, 0))
        val first = history.update(metric, frame, 0)
        val other = frame + (PanelMetric.MemoryAvailable to MetricSample.number(128.0, 10))
        assertSame(first, history.update(metric, other, 10, tick = 0))
        val gap = history.update(metric, emptyMap(), 20, tick = 0)
        assertEquals(listOf(ChartPoint(0, null)), gap)
        assertSame(gap, history.update(metric, emptyMap(), 25, tick = 0))
        assertEquals(listOf(ChartPoint(0, 30.0)), first)
        assertTrue(history.update(null, frame, 30, tick = 0).isEmpty())
        assertTrue(history.update(metric, frame, 40, tick = 0).isEmpty())
        assertEquals(listOf(ChartPoint(50, 30.0)), history.update(metric, frame, 50, tick = 1))
    }

    @Test fun unsupportedCurrentCreatesAGapRatherThanAZero() {
        val metric = PanelMetric.BatteryCurrent
        val history = PanelHistory()
        val first = currentNowSample(100000, 0)
        history.update(metric, mapOf(metric to first), 0)
        history.update(metric, mapOf(metric to first.copy(sampledAtMillis = 1000)), 1000)
        val missing = currentNowSample(null, 2000)
        assertEquals(listOf(ChartPoint(0, 100.0), ChartPoint(1000, 100.0), ChartPoint(2000, null)),
            history.update(metric, mapOf(metric to missing), 2000))
    }
    @Test fun aNewNormalizationReferenceResetsHistoryButRawTextPreferenceDoesNot() {
        val metric = PanelMetric.CpuSystem
        val history = PanelHistory()
        val first = MetricSample.number(50.0, 0).copy(cpuMethod = CpuMethod.LoadAverage, cpuRawValue = 4.0, cpuReference = 8.0)
        assertEquals(listOf(ChartPoint(0, 50.0)), history.update(metric, mapOf(metric to first), 0))
        assertEquals(listOf(ChartPoint(0, 50.0)),
            history.update(metric, mapOf(metric to first.copy(cpuShowRaw = true)), 0))
        val changed = first.copy(sampledAtMillis = 1000, cpuRawValue = 2.0, cpuReference = 4.0)
        assertEquals(listOf(ChartPoint(1000, 50.0)), history.update(metric, mapOf(metric to changed), 1000))
    }
    @Test fun taskPercentAndPolicyChangesNeverJoinIncompatibleHistory() {
        val metric = PanelMetric.CpuSystem
        val history = PanelHistory()
        fun frame(method: CpuMethod, at: Long, value: Double, policy: String? = null) =
            mapOf(metric to MetricSample.number(value, at).copy(cpuMethod = method, cpuPolicy = policy))
        history.update(metric, frame(CpuMethod.LoadAverage, 0, 2.0), 0)
        assertEquals(listOf(ChartPoint(1000, 1600.0)),
            history.update(metric, frame(CpuMethod.KernelTime, 1000, 1600.0, "policy0"), 1000))
        assertEquals(2, history.update(metric, frame(CpuMethod.KernelTime, 2000, 1200.0, "policy0"), 2000).size)
        assertEquals(listOf(ChartPoint(3000, 2000.0)),
            history.update(metric, frame(CpuMethod.KernelTime, 3000, 2000.0, "policy4"), 3000))
    }
    @Test fun cpuMethodChangeStartsANewHistorySegmentEvenWithTheSameUnits() {
        val metric = PanelMetric.CpuSystem
        val history = PanelHistory()
        fun reading(method: CpuMethod, at: Long) = mapOf(metric to MetricSample.number(20.0, at).copy(cpuMethod = method))
        history.update(metric, reading(CpuMethod.KernelTime, 0), 0)
        assertEquals(2, history.update(metric, reading(CpuMethod.KernelTime, 1000), 1000).size)
        assertEquals(listOf(ChartPoint(2000, 20.0)),
            history.update(metric, reading(CpuMethod.SchedulerEstimate, 2000), 2000))
        val waiting = MetricSample.waiting("New baseline").copy(cpuMethod = CpuMethod.IdleEstimate)
        assertEquals(listOf(ChartPoint(3000, null)), history.update(metric, mapOf(metric to waiting), 3000))
    }
    private val metric = PanelMetric.BatteryLevel
    @Test fun slowSamplesSurvivePastOneMinuteAndRendererReachesTheLeftEdge() {
        val history = PanelHistory()
        var points = emptyList<ChartPoint>()
        repeat(1201) { n ->
            points = history.update(metric, mapOf(metric to MetricSample.number(50.0, n * 2000L)), n * 2000L)
        }
        assertEquals(1201, points.size)
        assertEquals(0L, points.first().atMillis)
        val sticks = historySticks(historyBars(points, PlotRange(0.0, 100.0)), 1002f, 4f)
        assertEquals(-2f, sticks.first().centerX - sticks.first().width / 2, 0f)
        assertEquals(1002f, sticks.last().centerX + sticks.last().width / 2, 0f)
        // A new reading within the same chart tick neither adds nor expires slots.
        assertEquals(points, history.update(metric,
            mapOf(metric to MetricSample.number(50.0, 2_400_000)), 3_000_000, tick = 2_400_000))
    }

    @Test fun everyTickRepeatsTheCurrentReadingAndInvalidReadingsBreakLines() {
        val history = PanelHistory()
        val first = mapOf(metric to MetricSample.number(30.0, 0))
        assertEquals(listOf(ChartPoint(0, 30.0)), history.update(metric, first, 0))
        // A slow sensor: the next chart tick repeats its last reading.
        assertEquals(listOf(ChartPoint(0, 30.0), ChartPoint(1000, 30.0)), history.update(metric, first, 1000))
        // Within one tick, the newest slot follows a fresh reading.
        assertEquals(listOf(ChartPoint(0, 30.0), ChartPoint(1000, 35.0)),
            history.update(metric, mapOf(metric to MetricSample.number(35.0, 1500)), 1500, tick = 1000))
        // A late (Stale) reading is a point at its cached value, not a gap; a failure is the gap.
        val stale = history.update(metric, mapOf(metric to MetricSample(SampleState.Stale, MetricValue.Number(30.0), sampledAtMillis = 0)), 2000)
        assertEquals(ChartPoint(2000, 30.0), stale.last())
        assertNull(history.update(metric, mapOf(metric to MetricSample.unavailable("Gone", Brief.NoData)), 2500).last().value)
        assertEquals(ChartPoint(3000, 40.0), history.update(metric, mapOf(metric to MetricSample.number(40.0, 3000)), 3000).last())
    }
    @Test fun selectionCancellationPermissionAndWindowBoundsReleaseHistory() {
        val history = PanelHistory()
        repeat(MAX_CHART_HISTORY_SAMPLES + 2) { n ->
            history.update(metric, mapOf(metric to MetricSample.number(n.toDouble(), n.toLong())), n.toLong())
        }
        val retained = history.update(metric,
            mapOf(metric to MetricSample.number((MAX_CHART_HISTORY_SAMPLES + 1).toDouble(),
                (MAX_CHART_HISTORY_SAMPLES + 1).toLong())), (MAX_CHART_HISTORY_SAMPLES + 1).toLong())
        assertEquals(MAX_CHART_HISTORY_SAMPLES, retained.size)
        assertEquals(2L, retained.first().atMillis)
        assertTrue(history.update(metric, mapOf(metric to MetricSample.permission("Denied")), 10_000).isEmpty())
        history.update(metric, mapOf(metric to MetricSample.number(20.0, 20_000)), 20_000)
        assertTrue(history.update(null, emptyMap(), 30_000).isEmpty())
        assertEquals(listOf(ChartPoint(70_000, 0.0)), history.update(metric, mapOf(metric to MetricSample.number(0.0, 70_000)), 70_000))
    }
}
