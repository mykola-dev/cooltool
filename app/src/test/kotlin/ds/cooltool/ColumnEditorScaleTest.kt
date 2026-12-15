package ds.cooltool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColumnEditorScaleTest {
    @Test fun equalFontsAddOnlyEditorPadding() {
        val scale = ColumnEditorScale(24f, 24f, 8f)
        assertEquals(88f, scale.editorWidth(80f), 0f)
        assertEquals(80f, scale.panelWidth(88f), 0f)
    }

    @Test fun smallerPanelFontEnlargesEditorAndLargerFontShrinksIt() {
        assertEquals(168f, ColumnEditorScale(24f, 12f, 8f).editorWidth(80f), 0f)
        assertEquals(48f, ColumnEditorScale(24f, 48f, 8f).editorWidth(80f), 0f)
    }

    @Test fun inverseMappingAndLimitsStayInPanelUnitsAcrossTheFullFontRange() {
        (1..64).forEach { panelSp ->
            val scale = ColumnEditorScale(12f, panelSp.toFloat(), 8f)
            listOf(48f, 80f, 120f, 600f).forEach { width ->
                assertEquals(width, scale.panelWidth(scale.editorWidth(width)), .001f)
            }
            assertEquals(22f, scale.panelWidth(scale.editorRange.start - 100f), .001f)
            assertEquals(600f, scale.panelWidth(scale.editorRange.endInclusive + 100f), .001f)
            assertEquals(88f, scale.panelWidth(scale.editorWidth(80f) + scale.resizeStepDp), .001f)
        }
    }

    @Test fun textFitMatchesWhenEditorPaddingIsExcluded() {
        listOf(12f, 28f, 64f, 83f).forEach { panelFontPixels ->
            // Actual converted pixels, not a nominal sp ratio: nonlinear system
            // font scaling can give different proportional growth per size.
            val scale = ColumnEditorScale(31f, panelFontPixels, 8f)
            val panelWidth = 90f
            listOf(50f, 89f, 91f, 150f).forEach { readingWidth ->
                val editorContent = scale.editorWidth(panelWidth) - 8f
                assertEquals(readingWidth <= panelWidth,
                    readingWidth * scale.ratio <= editorContent)
            }
            assertTrue(scale.editorRange.start > 8f)
        }
    }
}
