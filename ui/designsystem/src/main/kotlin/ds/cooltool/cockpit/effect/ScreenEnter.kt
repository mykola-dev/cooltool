package ds.cooltool.cockpit.effect

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion

/**
 * Mockup `@keyframes screen-in`: whenever [key] changes the content fades in while
 * rising 8 dp (240 ms, ease-out). Instant with reduced motion.
 */
@Composable
fun Modifier.screenEnter(key: Any?): Modifier {
    val motion = Cockpit.motion
    val progress = remember(key) { Animatable(if (motion.reduced) 1f else 0f) }
    LaunchedEffect(key) { progress.animateTo(1f, motion.tween(240, CockpitMotion.EaseOut)) }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 8.dp.toPx()
    }
}
