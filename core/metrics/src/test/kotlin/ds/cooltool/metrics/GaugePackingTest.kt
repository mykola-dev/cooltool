package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class GaugePackingTest {
    @Test fun wrappingReservesOnlyWholeTouchingCellsAndNoFractionalBlankColumn() {
        assertEquals(96, gaugeStripWidthPx(280f, 48, 3))
        assertEquals(96, gaugeStripWidthPx(280f, 48, 8))
        assertEquals(48, gaugeStripWidthPx(280f, 48, 1))
        assertEquals(0, gaugeStripWidthPx(280f, 48, 0))
    }
    @Test fun fractionalDensityDoesNotRoundThreeCellsIntoATwoCellStrip() {
        // 6 dp * 2.625 density rounds each bar to 16 px. Reserve 3 * 16, not round(3 * 15.75).
        assertEquals(48, gaugeStripWidthPx(735f, 16, 3))
        for (cell in 1..64) for (count in 1..80) {
            val width = gaugeStripWidthPx(735f, cell, count)
            assertEquals(0, width % cell)
            assertTrue(width / cell <= count)
        }
    }
}
