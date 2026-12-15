package ds.cooltool.cockpit.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** 4/8 dp spacing rhythm. */
object CockpitSpacing {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s8 = 32.dp
    val s10 = 40.dp
    val s12 = 48.dp
    /** Horizontal page gutter. */
    val gutter = 16.dp
}

/** Fixed component sizes. */
object CockpitSizes {
    val touch = 48.dp
    val tab = 36.dp
    val bar = 64.dp
    val nav = 64.dp
    val power = 68.dp
    val icon = 24.dp
    val row = 56.dp
    val listRow = 72.dp
    val field = 56.dp
    val pill = 40.dp
}

/** Square language: barely rounded rectangles; circles only as deliberate contrast. */
object CockpitShapes {
    val radius = 4.dp
    val radiusSmall = 2.dp
    val radiusLarge = 4.dp
    val regular = RoundedCornerShape(radius)
    val small = RoundedCornerShape(radiusSmall)
    val large = RoundedCornerShape(radiusLarge)
    val pill = RoundedCornerShape(50)
}
