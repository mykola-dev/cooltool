package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class HistoryBarsTest {
    @Test fun wifiPercentBarsGrowUpAndSwitchBackToNativeDbmWithoutChangingHistory() {
        val range = PlotRange(-100.0, -30.0)
        val history = listOf(ChartPoint(0, -100.0), ChartPoint(1, -65.0), ChartPoint(2, null),
            ChartPoint(3, -30.0))
        val bars = visibleHistorySticks(history, range, 100f, 4f, percent = true).map { it.bar }
        assertEquals(listOf(HistoryBar(3, 0.0, 0.0), HistoryBar(2, .5, 0.0), HistoryBar(0, 1.0, 0.0)), bars)
        val native = visibleHistorySticks(history, range, 100f, 4f).map { it.bar }
        assertEquals(bars.map { it.value }, native.map { it.value })
        assertTrue(native.all { it.baseline == 1.0 })
    }

    @Test fun everyBuiltInPercentChoiceUsesTheSameBottomToTopGeometry() {
        val readings = mapOf(PanelMetric.MemoryTotal to MetricSample.number(8192.0, 0),
            PanelMetric.StorageTotal to MetricSample.number(65536.0, 0))
        val metrics = PanelMetric.entries.filter { DisplayUnit.Percent in displayUnitOptions(it) ||
            MetricCatalog[it].unit == MetricUnit.Percent }
        assertTrue(PanelMetric.WifiSignal in metrics && PanelMetric.CellSignal in metrics)
        metrics.forEach { metric ->
            val range = requireNotNull(plotRange(metric, readings, PanelAppearance())) { metric.toString() }
            val history = listOf(range.minimum, (range.minimum + range.maximum) / 2, range.maximum)
                .mapIndexed { i, value -> ChartPoint(i.toLong(), value) }
            val bars = visibleHistorySticks(history, range, 100f, 4f, percent = true).map { it.bar }
            listOf(0.0, .5, 1.0).zip(bars).forEach { (expected, bar) ->
                assertEquals(metric.toString(), expected, bar.value, 1e-12)
            }
            assertTrue(metric.toString(), bars.all { it.baseline == 0.0 })
        }
    }

    @Test fun percentWithCustomSignedOrPositiveBoundsClampsGeometryAndKeepsMissingSlots() {
        listOf(PlotRange(-80.0, -20.0), PlotRange(-20.0, 80.0), PlotRange(3.5, 4.2)).forEach { range ->
            val history = listOf(ChartPoint(0, range.minimum - 10), ChartPoint(1, Double.NaN),
                ChartPoint(2, null), ChartPoint(3, range.maximum + 10))
            val bars = visibleHistorySticks(history, range, 100f, 4f, percent = true).map { it.bar }
            assertEquals(listOf(HistoryBar(3, 0.0, 0.0), HistoryBar(0, 1.0, 0.0)), bars)
        }
    }

    @Test fun clippingBeforeNormalizationPreservesAllVisibleSlotsAndGaps() {
        val history = List(MAX_CHART_HISTORY_SAMPLES) { i ->
            ChartPoint(i.toLong(), if (i % 7 == 0) null else (i % 13 - 6).toDouble())
        }
        val range = PlotRange(-5.0, 5.0)
        val bars = historyBars(history, range)
        for (width in listOf(0f, 1f, 7f, 31.9f, 1080f, 16384f, Float.NaN)) {
            for (stick in listOf(.1f, 1f, 2.5f, 5.4f, 9999f, Float.POSITIVE_INFINITY)) {
                assertEquals(historySticks(bars, width, stick), visibleHistorySticks(history, range, width, stick))
            }
        }
    }

    @Test fun eachFiniteSampleHasASlotAndMissingSamplesAreGaps() {
        val history = listOf(ChartPoint(0, 25.0), ChartPoint(30_000, null),
            ChartPoint(45_000, 75.0), ChartPoint(60_000, 50.0))
        val bars = historyBars(history, PlotRange(0.0, 100.0))
        assertEquals(listOf(3, 1, 0), bars.map { it.slotsFromNewest })
        assertEquals(listOf(.25, .75, .5), bars.map { it.value })
        assertTrue(bars.all { it.baseline == 0.0 })
    }

    @Test fun signedBarsGrowFromZeroAndClampOnlyTheirGeometry() {
        val bars = historyBars(listOf(ChartPoint(0, -5000.0), ChartPoint(1, 0.0),
            ChartPoint(2, 5000.0)), PlotRange(-2000.0, 2000.0))
        assertEquals(listOf(0.0, .5, 1.0), bars.map { it.value })
        assertTrue(bars.all { it.baseline == .5 })
        assertEquals(1.0, historyBars(listOf(ChartPoint(0, -50.0)), PlotRange(-100.0, -30.0)).single().baseline, 0.0)
    }

    @Test fun invalidAndEmptySamplesCannotProduceBarsButOldFiniteSamplesRemain() {
        assertTrue(historyBars(emptyList(), PlotRange(0.0, 1.0)).isEmpty())
        val history = listOf(ChartPoint(0, 1.0), ChartPoint(1, Double.NaN),
            ChartPoint(65_000, Double.POSITIVE_INFINITY), ChartPoint(70_000, null))
        assertEquals(listOf(HistoryBar(3, 1.0, 0.0)), historyBars(history, PlotRange(0.0, 1.0)))
    }

    @Test fun widthsStayFixedAndOldSamplesAreClippedWithExactlyOnePixelGap() {
        val bars = (255 downTo 0).map { HistoryBar(it, .5, 0.0) }
        listOf(120f, 300f, 1000f).forEach { width ->
            val sticks = historySticks(bars, width, 12f)
            assertTrue(sticks.isNotEmpty())
            assertEquals(0, sticks.last().bar.slotsFromNewest)
            sticks.forEach {
                assertTrue(it.centerX + it.width / 2 > 0)
                assertTrue(it.centerX + it.width / 2 <= width)
                assertEquals(12f, it.width)
            }
            sticks.zipWithNext().forEach { (a, b) ->
                assertEquals(1f, b.centerX - a.centerX - (a.width + b.width) / 2, 0f)
            }
        }
        val sparse = listOf(HistoryBar(1, .5, 0.0), HistoryBar(0, .5, 0.0))
        assertEquals(8f, historySticks(sparse, 300f, 8f).first().width)
    }

    @Test fun slowHistoryFillsToTheGaugeBoundaryIncludingThePartiallyVisibleOldestStick() {
        // A 1 Hz source used to disappear after only 61 slots, far short of this
        // viewport. No cadence changes or stretched pixels may fill that gap.
        val history = (0..1200).map { ChartPoint(it * 1000L, 50.0) }
        val sticks = historySticks(historyBars(history, PlotRange(0.0, 100.0)), 1000f, 4f)
        assertEquals(200, sticks.size)
        assertEquals(1f, sticks.first().centerX - sticks.first().width / 2, 0f)
        assertEquals(1000f, sticks.last().centerX + sticks.last().width / 2, 0f)
        val partial = historySticks(historyBars(history, PlotRange(0.0, 100.0)), 1002f, 4f)
        assertEquals(-2f, partial.first().centerX - partial.first().width / 2, 0f)
        assertEquals(2f, partial.first().centerX + partial.first().width / 2, 0f)
        partial.zipWithNext().forEach { (a, b) ->
            assertEquals(1f, b.centerX - a.centerX - a.width, 0f)
        }
    }

    @Test fun SlowAndFastCadencesHaveTheSamePixelGapWithoutInventingSamples() {
        listOf(250L, 2_000L, 15_000L, 30_000L).forEach { interval ->
            val points = (0..2).map { ChartPoint(it * interval, 50.0) }
            val bars = historyBars(points, PlotRange(0.0, 100.0))
            listOf(1f, 2.75f, 3.5f).forEach { density ->
                val sticks = historySticks(bars, 879f, 2 * density)
                assertEquals(3, sticks.size)
                sticks.zipWithNext().forEach { (a, b) ->
                    assertEquals(1f, b.centerX - a.centerX - a.width, 0f)
                }
                assertEquals(879f, sticks.last().centerX + sticks.last().width / 2, 0f)
            }
        }
    }

    @Test fun missingLatestSampleLeavesAnEmptySlotInsteadOfSlidingOldDataIntoItsPlace() {
        val history = listOf(ChartPoint(0, 50.0), ChartPoint(2_000, null), ChartPoint(4_000, null))
        val sticks = historySticks(historyBars(history, PlotRange(0.0, 100.0)), 100f, 4f)
        assertEquals(1, sticks.size)
        assertEquals(88f, sticks.single().centerX, 0f)
        assertEquals(2, sticks.single().bar.slotsFromNewest)
        assertTrue(historySticks(emptyList(), 100f, 4f).isEmpty())
        assertTrue(historySticks(listOf(HistoryBar(0, .5, 0.0)), Float.NaN, 4f).isEmpty())
    }

    @Test fun appearanceAndPortableProfilesRoundTripWithoutChangingSampling() {
        val original = PanelAppearance()
        val appearance = original.copy(charts = listOf(ChartLane(ChartSource.Equalizer, 0x66123456L)), chartBarWidthDp = 7f)
        assertEquals(original.requestedMetrics, appearance.requestedMetrics)
        val profile = PanelProfile("bars", "Bars", content = ProfileContent(appearance = appearance))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertEquals(appearance, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
        assertThrows(IllegalArgumentException::class.java) { original.copy(chartBarWidthDp = 0f) }
    }
}
