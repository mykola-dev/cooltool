package ds.cooltool.panel

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class PanelReadingsTest {
    private val cpu = PanelMetric.CpuSystem
    private val ram = PanelMetric.MemoryAvailable
    private val total = PanelMetric.MemoryTotal
    private val first = MetricSample.number(35.0, 1).copy(cpuMethod = CpuMethod.KernelTime)

    @Test fun aChartTickOrAnotherReadingDoesNotInvalidateLabelsOrCaptionGeometry() {
        val source = mutableStateOf(PanelSnapshot(mapOf(cpu to first)))
        val label = source.sampleFor(cpu)
        val caption = source.methodFor(cpu)
        val chart = source.historyFor(cpu)
        val changed = mutableListOf<String>()
        val observer = SnapshotStateObserver { it() }
        val record: (String) -> Unit = { changed.add(it) }
        observer.start()
        try {
            observer.observeReads("label", record) { assertEquals(first, label.value) }
            observer.observeReads("caption", record) { assertEquals(first.cpuMethod, caption.value) }
            observer.observeReads("chart", record) { assertTrue(chart.value.isEmpty()) }
            Snapshot.withMutableSnapshot {
                source.value = source.value.copy(readings = mapOf(cpu to first, ram to MetricSample.number(4.0, 2)))
            }
            assertTrue(changed.isEmpty())
            Snapshot.withMutableSnapshot {
                source.value = source.value.copy(histories = mapOf(cpu to listOf(ChartPoint(2, 35.0))))
            }
            assertEquals(listOf("chart"), changed)
            // A redraw subscribes again with the new history as its baseline.
            observer.observeReads("chart", record) { assertEquals(1, chart.value.size) }
            changed.clear()
            Snapshot.withMutableSnapshot {
                source.value = source.value.copy(readings = mapOf(cpu to first.copy(state = SampleState.Stale)))
            }
            assertEquals(listOf("label"), changed)
            source.value = PanelSnapshot(mapOf(cpu to first.copy(cpuMethod = CpuMethod.LoadAverage)), mapOf(ram to emptyList()))
            assertEquals(CpuMethod.LoadAverage, caption.value)
            assertTrue(chart.value.isEmpty())
        } finally {
            observer.stop()
        }
    }

    @Test fun measuredTotalCanChangeTheScaleWithoutChangingTheSample() {
        val sample = MetricSample.number(25.0, 1)
        val source = mutableStateOf(PanelSnapshot(mapOf(ram to sample)))
        val range = source.rangeFor(ram, PanelAppearance())
        assertNull(range.value)
        for (capacity in listOf(100.0, 200.0)) {
            source.value = PanelSnapshot(mapOf(ram to sample, total to MetricSample.number(capacity, 2)))
            assertEquals(PlotRange(0.0, capacity), range.value)
        }
        source.value = PanelSnapshot()
        assertNull(range.value)
    }

    @Test fun disabledSlotsOverrideIncomingValuesWithoutChangingPreviewOrWaitingState() {
        val source = mutableStateOf(PanelSnapshot(mapOf(cpu to first)))
        val masked = source.withDisabledRows(setOf(cpu))
        assertEquals(Brief.Disabled, masked.sampleFor(cpu).value.brief)
        assertNull(masked.sampleFor(cpu).value.value)
        assertEquals(first, source.sampleFor(cpu).value)
        assertEquals(SampleState.Waiting, masked.sampleFor(ram).value.state)
        source.value = PanelSnapshot(mapOf(ram to first))
        assertEquals(first, masked.sampleFor(ram).value)
        assertEquals(Brief.Disabled, masked.sampleFor(cpu).value.brief)
    }
}
