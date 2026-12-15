package ds.cooltool.engine

import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class PreviewReadingsTest {
    private val metric = PanelMetric.BatteryLevel
    private val style = PanelAppearance(visibleMetrics = setOf(metric))
    private val sampling = SamplingSettings()
    private val ready = MetricSample.number(42.0, 1234)

    @Test fun editorKeepsLastReadingWhileLiveConsumersWaitAndFreshReadingsReplaceIt() {
        val cache = PreviewReadings()
        cache.record(PanelSnapshot(mapOf(metric to ready)), style, sampling)
        val waiting = PanelSnapshot(mapOf(metric to MetricSample()))
        val cached = cache.merge(waiting, style, sampling).readings.getValue(metric)
        assertEquals(ready.value, cached.value)
        assertEquals(ready.sampledAtMillis, cached.sampledAtMillis)
        assertEquals(SampleState.Stale, cached.state)
        assertNull(waiting.readings.getValue(metric).value)
        val fresh = PanelSnapshot(mapOf(metric to MetricSample.number(43.0, 5678)))
        assertEquals(fresh, cache.merge(fresh, style, sampling))
        cache.record(fresh, style, sampling)
        assertEquals(MetricValue.Number(43.0), cache.merge(PanelSnapshot(), style, sampling).readings[metric]?.value)
    }

    @Test fun disabledDeletedChangedSourcesAndErrorsNeverUseThePreviewCache() {
        val cache = PreviewReadings()
        cache.record(PanelSnapshot(mapOf(metric to ready)), style, sampling)
        assertFalse(metric in cache.merge(PanelSnapshot(), style.withSensorEnabled(metric, false), sampling).readings)
        assertFalse(metric in cache.merge(PanelSnapshot(), style, sampling.copy(memoryMethod = MemoryMethod.FreeCached)).readings)
        val failed = PanelSnapshot(mapOf(metric to MetricSample.unavailable("Failure", Brief.Failed)))
        assertEquals(failed, cache.merge(failed, style, sampling))
        cache.record(PanelSnapshot(), style.withSensorEnabled(metric, false), sampling)
        assertFalse(metric in cache.merge(PanelSnapshot(), style, sampling).readings)
    }
}
