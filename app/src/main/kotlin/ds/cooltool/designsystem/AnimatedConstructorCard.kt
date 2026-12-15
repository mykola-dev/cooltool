package ds.cooltool.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot

/**
 * Animate only the drawing, not the layout/drop coordinates. Flow reflow and
 * shared-column widths immediately expose their final geometry to drag routing.
 * Parent-local positions deliberately exclude horizontal scroll translation.
 *
 * A card that moves to another row is a new composition there. With [memory] and [id]
 * it starts from its last on-screen position and glides in, instead of appearing in place.
 */
@Composable
internal fun AnimatedConstructorCard(
    modifier: Modifier = Modifier, animate: Boolean = true,
    memory: MutableMap<Any, Offset>? = null, id: Any? = null,
    content: @Composable () -> Unit,
) {
    // Direct manipulation (column resizing) must track the finger: snap instead of easing.
    val animated by rememberUpdatedState(animate)
    var target by remember { mutableStateOf<Offset?>(null) }
    var entry by remember { mutableStateOf<Offset?>(null) }
    var initialized by remember { mutableStateOf(false) }
    val position = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    LaunchedEffect(target) {
        val destination = target ?: return@LaunchedEffect
        val from = entry
        entry = null
        if (!initialized && from != null && animated) {
            position.snapTo(from)
            initialized = true
            position.animateTo(destination, tween(180, easing = FastOutSlowInEasing))
        } else if (!initialized || !animated) {
            position.snapTo(destination)
            initialized = true
        } else position.animateTo(destination, tween(180, easing = FastOutSlowInEasing))
    }
    Box(modifier
        .then(if (memory != null && id != null) Modifier.onGloballyPositioned {
            // Global callbacks also follow page scrolling, keeping the remembered spot current.
            if (it.isAttached) memory[id] = it.positionInRoot()
        } else Modifier)
        .onPlaced {
            val local = it.positionInParent()
            if (memory != null && id != null && !initialized && target == null) {
                // Only the first placement of a fresh composition flies in from elsewhere.
                val previous = memory[id]
                val root = it.positionInRoot()
                if (previous != null && previous != root) entry = local + (previous - root)
            }
            target = local
        }) {
        Box(Modifier.graphicsLayer {
            val goal = target
            val start = entry
            val delta = when {
                initialized && goal != null -> position.value - goal
                start != null && goal != null -> start - goal
                else -> Offset.Zero
            }
            translationX = delta.x
            translationY = delta.y
        }) { content() }
    }
}
