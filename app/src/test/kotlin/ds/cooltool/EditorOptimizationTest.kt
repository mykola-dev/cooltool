package ds.cooltool

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import ds.cooltool.engine.ProfilesState
import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class EditorOptimizationTest {
    private val cpu = PanelMetric.CpuSystem
    private val ram = PanelMetric.MemoryAvailable

    @Test fun gridTracksBothLocalAndFlatPositionsAcrossUnevenRows() {
        val battery = PanelMetric.BatteryLevel
        val grid = EditorGrid(listOf(listOf(cpu, ram), listOf(battery)))
        assertEquals(3, grid.size)
        assertEquals(EditorGrid.Slot(0, 1, 1), grid[ram])
        assertEquals(EditorGrid.Slot(1, 0, 2), grid[battery])
        assertEquals(EditorGrid.Slot(-1, 0, -1), EditorGrid(emptyList())[cpu])
    }

    @Test fun cardOverridesStayInTheEditorAndRespectOrientation() {
        val panel = PanelAppearance.fresh().copy(
            gaugeCaption = GaugeCaption.None, gaugeLengthDp = 80, gaugeWidths = mapOf(cpu to 12f),
        )
        assertEquals(panel.copy(textOutlineDp = 0f), panel.cardAppearance(false, false))
        val vertical = panel.cardAppearance(true, false)
        assertEquals(GaugeCaption.Text, vertical.gaugeCaption)
        assertTrue(vertical.gaugeWidths.isEmpty())
        assertEquals(16f, requireNotNull(vertical.gaugeWidthDp), 0f)
        assertEquals(48, vertical.gaugeHeightDp)
        assertNull(vertical.gaugeLengthDp)
        val horizontal = panel.copy(gaugeCaption = GaugeCaption.Icon).cardAppearance(true, true)
        assertEquals(GaugeCaption.Icon, horizontal.gaugeCaption)
        assertEquals(panel.gaugeLengthDp, horizontal.gaugeLengthDp)
        assertEquals(panel.gaugeHeightDp, horizontal.gaugeHeightDp)
        assertEquals(mapOf(cpu to 12f), panel.gaugeWidths)
    }

    @Test fun profileRevisionDoesNotInvalidateNavigationButSwitchingProfilesDoes() {
        val saved = ProfileCollection("a", listOf(PanelProfile("a", "One"), PanelProfile("b", "Two")))
        val source = mutableStateOf(ProfilesState(saved = saved))
        val facts = source.navigationFacts()
        checkInvalidations(
            read = { assertEquals("a", facts.value.activeId) },
            ignored = { source.value = ProfilesState(saved = saved.replace(saved.active.copy(revision = 1))) },
            observed = { source.value = ProfilesState(saved = saved.select("b")) },
        )
    }

    @Test fun joystickDirectionDoesNotInvalidateTheShellButReleaseDoes() {
        val source = mutableStateOf<PositionVector?>(PositionVector(0.1, 0.2))
        val held = source.isHeld()
        checkInvalidations(
            read = { assertTrue(held.value) },
            ignored = { source.value = PositionVector(-0.5, 0.1) },
            observed = { source.value = null },
        )
    }

    private fun checkInvalidations(read: () -> Unit, ignored: () -> Unit, observed: () -> Unit) {
        val observer = SnapshotStateObserver { it() }
        var invalidations = 0
        observer.start()
        try {
            observer.observeReads("root", { invalidations++ }, read)
            Snapshot.withMutableSnapshot(ignored)
            assertEquals(0, invalidations)
            Snapshot.withMutableSnapshot(observed)
            assertEquals(1, invalidations)
        } finally {
            observer.stop()
        }
    }
}
