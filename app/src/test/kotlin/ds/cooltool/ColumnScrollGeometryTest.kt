package ds.cooltool

import org.junit.Assert.assertEquals
import org.junit.Test

class ColumnScrollGeometryTest {
    @Test fun sharedExtentIncludesAllColumnsAndGapsRegardlessOfRowLength() {
        assertEquals(308f, columnContentWidth(listOf(80f, 120f, 100f), 4f), 0f)
        assertEquals(80f, columnContentWidth(listOf(80f), 4f), 0f)
        assertEquals(0f, columnContentWidth(emptyList(), 4f), 0f)
    }

    @Test fun allBoundariesMoveByExactlyTheSharedOffsetWithIndependentWidths() {
        val widths = listOf(80f, 120f, 100f)
        assertEquals(82f, columnBoundary(widths, 0, 4f, 0), 0f)
        assertEquals(206f, columnBoundary(widths, 1, 4f, 0), 0f)
        widths.indices.forEach { index ->
            assertEquals(columnBoundary(widths, index, 4f, 0) - 137,
                columnBoundary(widths, index, 4f, 137), 0f)
        }
    }
}
