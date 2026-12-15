package ds.cooltool.cockpit.icon

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class IconFitTest {
    private fun center(bounds: Rect, fit: IconFit) =
        (bounds.center.x * fit.scale + fit.dx) to (bounds.center.y * fit.scale + fit.dy)

    @Test fun offCentreGlyphsAreCentredWithoutChangingTheGridScale() {
        // Wifi-like glyph: the grid leaves it low in the box.
        val bounds = Rect(2f, 9f, 22f, 19.5f)
        val fit = iconFit(bounds, 48f, 0f, fill = false)
        assertEquals(2f, fit.scale, 1e-4f)
        assertEquals(24f to 24f, center(bounds, fit))
    }

    @Test fun fillRemovesInternalPaddingAndKeepsTheStrokeInside() {
        val bounds = Rect(7f, 7f, 17f, 21f)
        val fit = iconFit(bounds, 20f, 2f, fill = true)
        // The tall side spans the box minus the stroke: half a stroke stays free on each end.
        assertEquals(18f, bounds.height * fit.scale, 1e-4f)
        assertEquals(10f to 10f, center(bounds, fit))
    }

    @Test fun linesStillCentre() {
        val bounds = Rect(5f, 12f, 19f, 12f)
        val fit = iconFit(bounds, 10f, 1f, fill = true)
        assertEquals(5f to 5f, center(bounds, fit))
    }
}
