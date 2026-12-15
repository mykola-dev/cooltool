package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelAnchoringTest {
    @Test fun resizingOnlyMovesLeftWhenRightEdgeWouldOverflow() {
        assertEquals(120, anchoredPanelLeft(120, 80, 400, false))
        assertEquals(100, anchoredPanelLeft(120, 80, 100, false))
        assertEquals(100, anchoredPanelLeft(100, 160, 400, false))
        assertEquals(160, anchoredPanelLeft(100, 160, 400, true))
        assertEquals(0, anchoredPanelLeft(100, 160, 0, false))
        assertEquals(160, anchoredPanelLeft(null, 160, 400, false))
    }
}
