package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PanelPlotsTest {
    @Test fun prefixesAreShortUniqueAndDoNotHideCpuScope() {
        assertTrue(MetricCatalog.descriptors.all { it.shortLabel.length in 1..2 })
        assertEquals(PanelMetric.entries.size, MetricCatalog.descriptors.map { it.shortLabel }.distinct().size)
        assertNotEquals(MetricCatalog[PanelMetric.CpuSystem].shortLabel, MetricCatalog[PanelMetric.CpuProcess].shortLabel)
    }
    @Test fun columnsFillDownAndKeepTheRequestedNumberOfCells() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5)), tableColumns((1..5).toList(), 2))
        assertEquals(listOf(listOf(1), listOf(2), emptyList<Int>(), emptyList<Int>()), tableColumns(listOf(1, 2), 4))
        assertThrows(IllegalArgumentException::class.java) { tableColumns(listOf(1), 0) }
        assertEquals(2, fittingColumns(3, 230.0, 90.0, 6.0))
        assertEquals(3, fittingColumns(3, 300.0, 90.0, 6.0))
        assertEquals(1, fittingColumns(4, 20.0, 90.0, 6.0))
    }
    @Test fun visibilityCanBeGaugeOnlyChartOnlyOrUnplacedWithoutInvalidPlots() {
        assertEquals(emptySet<PanelMetric>(), PanelAppearance(visibleMetrics = emptySet(), gauges = setOf(PanelMetric.BatteryLevel)).visibleMetrics)
        PanelAppearance(visibleMetrics = emptySet(), charts = listOf(ChartLane(ChartSource.History(PanelMetric.MemoryAvailable))))
        assertTrue(PanelAppearance(visibleMetrics = emptySet()).samplingIntervals(SamplingSettings()).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(gauges = setOf(PanelMetric.Clock)) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(charts = listOf(ChartLane(ChartSource.History(PanelMetric.NetworkTransport)))) }
    }
    @Test fun rangesClampOnlyTheVisualAndRequireFiniteOrderedBounds() {
        val range = PlotRange(-100.0, 100.0)
        assertEquals(.5, range.fraction(0.0), 0.0)
        assertEquals(0.0, range.fraction(-200.0), 0.0)
        assertEquals(1.0, range.fraction(200.0), 0.0)
        assertEquals(200.0, MetricSample.number(200.0, 0).plotValue()!!, 0.0)
        listOf(0.0 to 0.0, 1.0 to -1.0, Double.NaN to 1.0, 0.0 to Double.POSITIVE_INFINITY).forEach { (a, b) ->
            assertThrows(IllegalArgumentException::class.java) { PlotRange(a, b) }
        }
        // A late reading plots at its cached value like a ready one; a missing value never does.
        assertEquals(30.0, MetricSample(SampleState.Stale, MetricValue.Number(30.0)).plotValue()!!, 0.0)
        assertEquals(7.0, MetricSample(SampleState.Stale, MetricValue.Satellites(7, 12)).plotValue()!!, 0.0)
        assertNull(MetricSample(SampleState.Stale).plotValue())
        assertEquals(true, MetricSample(SampleState.Stale, MetricValue.Label("Charging", true)).binaryValue())
        assertNull(MetricSample.unavailable("Gone", Brief.NoData).copy(value = MetricValue.Label("Charging", true)).binaryValue())
        assertEquals(.3, gaugeFillFraction(MetricSample(SampleState.Stale, MetricValue.Number(30.0)).plotValue()!!, PlotRange(0.0, 100.0), false)!!, 1e-9)
        assertNull(MetricSample.unavailable("Missing", Brief.NoData).plotValue())
        assertEquals(0.0, MetricSample.number(0.0, 0).plotValue()!!, 0.0)
    }
    @Test fun capacityRangeNeedsARealTotalAndDependencyDoesNotSpeedUpSlowSampling() {
        val appearance = PanelAppearance(visibleMetrics = emptySet(), gauges = setOf(PanelMetric.MemoryAvailable))
        assertNull(plotRange(PanelMetric.MemoryAvailable, emptyMap(), appearance))
        assertEquals(PlotRange(0.0, 800.0), plotRange(PanelMetric.MemoryAvailable,
            mapOf(PanelMetric.MemoryTotal to MetricSample.number(800.0, 0)), appearance))
        val settings = SamplingSettings(overrides = mapOf(PanelMetric.MemoryAvailable to RefreshRate.Custom(60_000)))
        assertEquals(60_000L, appearance.samplingIntervals(settings)[PanelMetric.MemoryTotal])
        assertEquals(setOf(PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal), appearance.requestedMetrics)
    }
    @Test fun orderEditsPreserveAllStableIdsAndSkipHiddenLabels() {
        val initial = PanelAppearance()
        val moved = initial.moveVisible(PanelMetric.MemoryAvailable, -1)
        assertEquals(PanelMetric.MemoryAvailable, moved.order.filter { it in moved.visibleMetrics }.first())
        assertEquals(PanelMetric.entries.toSet(), moved.order.toSet())
        assertEquals(moved, moved.moveVisible(PanelMetric.MemoryAvailable, -1))
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(order = emptyList()) }
    }
}
