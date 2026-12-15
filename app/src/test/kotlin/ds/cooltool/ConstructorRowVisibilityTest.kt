package ds.cooltool

import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.*
import org.junit.Test

class ConstructorRowVisibilityTest {
    @Test fun persistentFooterRoutesToNewRowBeforeAndAfterPreviewCompaction() {
        val original = listOf(listOf(PanelMetric.BatteryLevel, PanelMetric.BatteryVoltage))
        assertEquals(1, createRowDestination(original))
        val dragging = original + listOf(emptyList())
        assertEquals(1, createRowDestination(dragging))
        val expanded = reorderCardPreview(dragging, PanelMetric.BatteryLevel, 1, 0)
        assertEquals(2, createRowDestination(expanded))
        val collapsed = reorderCardPreview(expanded, PanelMetric.BatteryLevel, 0, 0)
        assertEquals(1, createRowDestination(collapsed))
        assertEquals(1, createRowDestination(collapsed.filter { it.isNotEmpty() }))
        assertEquals(0, createRowDestination(emptyList()))
    }

    @Test fun emptiedSourceCollapsesWhileOnlyTrailingSlotOffersCreation() {
        val preview = reorderCardPreview(
            listOf(listOf(PanelMetric.BatteryLevel), listOf(PanelMetric.BatteryVoltage), emptyList()),
            PanelMetric.BatteryLevel, 1, 0)
        assertFalse(isVisibleConstructorRow(preview, 0))
        assertFalse(isCreateRow(preview, 0))
        assertTrue(isVisibleConstructorRow(preview, 1))
        assertTrue(isCreateRow(preview, 2))
        assertEquals(1, preview.indices.count { isCreateRow(preview, it) })
    }

    @Test fun emptyMiddleAndExitingSlotsNeverBecomeExtraTargets() {
        val rows = listOf(listOf(PanelMetric.BatteryLevel), emptyList(), emptyList())
        assertFalse(isVisibleConstructorRow(rows, 1))
        assertTrue(isCreateRow(rows, 2))
        assertFalse(isVisibleConstructorRow(rows, 3))
        assertFalse(isCreateRow(rows, 3))
    }
}
