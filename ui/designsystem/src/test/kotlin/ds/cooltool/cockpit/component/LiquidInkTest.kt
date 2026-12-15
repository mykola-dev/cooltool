package ds.cooltool.cockpit.component

import org.junit.Assert.assertEquals
import org.junit.Test

class LiquidInkTest {
    @Test
    fun settledInkMatchesTheSegment() {
        val ink = liquidInk(1f, x = 10f, w = 100f, top = 3f, h = 40f, startRadius = 20f, endRadius = 4f, maxBulge = 6f)
        assertEquals(10f, ink.left, 1e-4f)
        assertEquals(100f, ink.width, 1e-4f)
        assertEquals(40f, ink.height, 1e-4f)
        assertEquals(20f, ink.startRadius, 1e-4f)
        assertEquals(4f, ink.endRadius, 1e-4f)
    }

    @Test
    fun earlyInkIsACentredRoundDroplet() {
        val ink = liquidInk(.2f, x = 10f, w = 100f, top = 0f, h = 40f, startRadius = 20f, endRadius = 4f, maxBulge = 6f)
        assertEquals(20f, ink.width, 1e-4f)
        assertEquals(20f, ink.height, 1e-4f)
        assertEquals(60f, ink.left + ink.width / 2, 1e-4f)
        assertEquals(10f, ink.startRadius, 1e-4f)
        assertEquals(10f, ink.endRadius, 1e-4f)
    }

    @Test
    fun overshootBulgesOnlyUpToTheLimit() {
        val ink = liquidInk(1.6f, x = 0f, w = 100f, top = 0f, h = 40f, startRadius = 20f, endRadius = 20f, maxBulge = 6f)
        assertEquals(106f, ink.width, 1e-4f)
        assertEquals(40f, ink.height, 1e-4f)
    }

    @Test
    fun segmentNarrowerThanTheTrackOrUnmeasuredDoesNotThrow() {
        listOf(0f, .5f, 1f, 1.4f).forEach { level ->
            liquidInk(level, x = 0f, w = 0f, top = 0f, h = 40f, startRadius = 20f, endRadius = 20f, maxBulge = 6f)
            liquidInk(level, x = 0f, w = 16f, top = 0f, h = 68f, startRadius = 34f, endRadius = 4f, maxBulge = 6f)
        }
    }
}
