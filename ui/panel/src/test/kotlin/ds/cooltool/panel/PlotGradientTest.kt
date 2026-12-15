package ds.cooltool.panel

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class PlotGradientTest {
    @Test fun shadingChangesLightnessWithoutMakingTransparentBarsOpaque() {
        listOf(0f, .25f, .5f, 1f).forEach { alpha ->
            val base = Color(.3f, .5f, .7f, alpha)
            val (top, bottom) = plotGradientColors(base)
            assertEquals(base.alpha, top.alpha, .001f)
            assertEquals(base.alpha, bottom.alpha, .001f)
            if (alpha > 0) {
                assertTrue(top.red > base.red)
                assertTrue(bottom.red < base.red)
            }
        }
    }
}
