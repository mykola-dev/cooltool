package ds.cooltool.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class MissingGaugeDotsTest {
    private val density = 3f

    @Test fun dotsFollowTheBarThicknessWithinBounds() {
        // A 16 dp bar: 1 dp dots about 4 dp apart.
        val bar = missingGaugeDots(16 * density, 48 * density, 0f, density)!!
        assertEquals(1f * density, bar.diameter, .001f)
        assertEquals(4f * density, bar.step, .25f * density)
        // Thin bars keep visible dots and gaps; thick ones stay sparse.
        val thin = missingGaugeDots(4 * density, 48 * density, 0f, density)!!
        assertEquals(.75f * density, thin.diameter, .001f)
        assertTrue(thin.step >= 2.3f * density)
        val thick = missingGaugeDots(48 * density, 48 * density, 0f, density)!!
        assertEquals(1.25f * density, thick.diameter, .001f)
        assertTrue(thick.step <= 5.3f * density)
    }

    @Test fun aWholeNumberOfDotsGoesAroundTheOutline() {
        val width = 16 * density; val height = 48 * density; val corner = 4 * density
        val dots = missingGaugeDots(width, height, corner, density)!!
        val w = width - dots.diameter; val h = height - dots.diameter
        val r = corner - dots.diameter / 2
        val perimeter = 2 * (w + h) - (8 - 2 * PI.toFloat()) * r
        val count = perimeter / dots.step
        assertEquals(Math.round(count).toFloat(), count, .001f)
    }

    @Test fun aBarThinnerThanADotDrawsNothing() {
        assertNull(missingGaugeDots(.5f, 48 * density, 0f, density))
    }
}
