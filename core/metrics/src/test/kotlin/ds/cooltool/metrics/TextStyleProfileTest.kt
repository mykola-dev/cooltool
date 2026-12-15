package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextStyleProfileTest {
    private fun profile(appearance: PanelAppearance) =
        PanelProfile("style", "Style", content = ProfileContent(appearance = appearance))

    @Test fun boldItalicOutlineVerticalPaddingAndHalfBarsRoundTrip() {
        val appearance = PanelAppearance(fontBold = true, fontItalic = true, textOutlineDp = 7 / 5f, textOutlineArgb = 0x80FF0000L,
            textBlockPaddingDp = 3, textBlockVerticalPaddingDp = 9, chartBarWidthDp = .5f)
        val document = ProfileCodec.export(profile(appearance))
        assertEquals(appearance, ProfileCodec.decode(document).content.appearance)
        val collection = ProfileCollection("style", listOf(profile(appearance)))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }

    @Test fun newProfilesAreBoldAndStoredOnesKeepRegularText() {
        assertTrue(PanelAppearance.fresh().fontBold)
        assertFalse(ProfileCodec.decode(ProfileCodec.export(profile(PanelAppearance()))).content.appearance.fontBold)
    }

    @Test fun outlineAndBoundsFailClosed() {
        assertEquals(PanelAppearance(textOutlineDp = .6f).textOutlineDp, .6f)
        listOf(-.2f, 4.2f, .5f, .25f, Float.NaN).forEach {
            assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textOutlineDp = it) }
        }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(chartBarWidthDp = 0f) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textOutlineArgb = 0x1_0000_0000L) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(textBlockVerticalPaddingDp = 25) }
    }
}
