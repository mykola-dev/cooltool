package ds.cooltool

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class CatalogReadingsTest {
    private val cpu = PanelMetric.CpuSystem
    private val ram = PanelMetric.MemoryAvailable

    @Test fun unrelatedFramesDoNotInvalidateTheObservedRow() {
        val sample = MetricSample.number(42.0, 1)
        val source = mutableStateOf(PanelSnapshot(mapOf(cpu to sample)))
        val row = source.catalogReading(cpu)
        val observer = SnapshotStateObserver { it() }
        var invalidations = 0
        observer.start()
        try {
            observer.observeReads(cpu, { invalidations++ }) { assertEquals(sample, row.value) }
            Snapshot.withMutableSnapshot {
                source.value = PanelSnapshot(mapOf(cpu to sample, ram to MetricSample.number(2.0, 2)))
            }
            assertEquals(0, invalidations)
            Snapshot.withMutableSnapshot { source.value = PanelSnapshot() }
            assertEquals(1, invalidations)
        } finally {
            observer.stop()
        }
    }

    @Test fun onlyEligibleWaitingRowsDriveTheSharedAnimation() {
        val empty = PanelSnapshot()
        assertTrue(empty.hasWaitingRow(listOf(cpu)))
        assertFalse(empty.hasWaitingRow(emptyList()))
        for (state in SampleState.entries) {
            val snapshot = PanelSnapshot(mapOf(cpu to MetricSample(state)))
            assertEquals(state == SampleState.Waiting, snapshot.hasWaitingRow(listOf(cpu)))
            assertTrue(snapshot.hasWaitingRow(listOf(cpu, ram)))
        }
    }

    @Test fun rowTracksItsSampleAcrossUpdatesRemovalAndReentry() {
        val source = mutableStateOf(PanelSnapshot())
        val row = source.catalogReading(cpu)
        assertNull(row.value)
        val first = MetricSample.number(42.0, 1)
        source.value = PanelSnapshot(mapOf(cpu to first))
        assertEquals(first, row.value)
        source.value = PanelSnapshot(mapOf(cpu to first, ram to MetricSample.number(30.0, 2)))
        assertEquals(first, row.value)
        val stale = first.copy(state = SampleState.Stale)
        source.value = PanelSnapshot(mapOf(cpu to stale))
        assertEquals(stale, row.value)
        source.value = PanelSnapshot()
        assertNull(row.value)
        source.value = PanelSnapshot(mapOf(cpu to MetricSample.waiting("Restart")))
        assertEquals(SampleState.Waiting, row.value?.state)
    }
}
