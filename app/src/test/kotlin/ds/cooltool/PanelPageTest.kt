package ds.cooltool

import org.junit.Assert.*
import org.junit.Test

class PanelPageTest {
    @Test fun cleanSessionsAllowEveryPageInApprovedOrder() {
        assertEquals(listOf(R.string.page_layout, R.string.page_style, R.string.page_chart, R.string.page_position), PanelPage.entries.map { it.title })
        assertTrue(PanelPage.entries.all { it.editToFinish(appearanceDirty = false, positionDirty = false) == null })
    }

    @Test fun crossingIntoPositionSavesAppearanceInsteadOfDisablingTheTab() {
        PanelPage.entries.forEach {
            assertEquals(if (it == PanelPage.Position) PanelPage.Layout else null,
                it.editToFinish(appearanceDirty = true, positionDirty = false))
        }
    }

    @Test fun crossingIntoAppearanceSavesPositionInsteadOfDisablingTheTabs() {
        PanelPage.entries.forEach {
            assertEquals(if (it != PanelPage.Position) PanelPage.Position else null,
                it.editToFinish(appearanceDirty = false, positionDirty = true))
        }
    }
}
