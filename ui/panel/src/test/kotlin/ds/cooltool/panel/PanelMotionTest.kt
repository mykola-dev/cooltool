package ds.cooltool.panel

import org.junit.Assert.*
import org.junit.Test

class PanelMotionTest {
    @Test fun startsHiddenAndSettlesAtNativeSize() {
        assertEquals(0f, panelEntranceScale(0f), .00001f)
        assertEquals(1f, panelEntranceScale(1f), .00001f)
    }

    @Test fun entranceDeceleratesWithoutReboundOrCrossingWindowBounds() {
        var previous = 0f
        (0..1000).forEach { step ->
            val scale = panelEntranceScale(step / 1000f)
            assertTrue(scale in 0f..1f)
            assertTrue(scale >= previous)
            previous = scale
        }
        assertEquals(.75f, panelEntranceScale(.5f), .00001f)
        assertTrue(panelEntranceScale(.25f) > panelEntranceScale(.75f) - panelEntranceScale(.5f))
    }
}
