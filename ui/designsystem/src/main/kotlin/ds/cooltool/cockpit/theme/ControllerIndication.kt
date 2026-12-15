package ds.cooltool.cockpit.theme

import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Retains the normal ripple and adds an inset focus ring for remote/keyboard navigation.
 * The ring follows [shape] (the control's own clip, so it is never cut off at the
 * corners) and carries a dark inner line so it stays visible on accent-filled controls.
 */
internal data class ControllerIndication(
    val ripple: IndicationNodeFactory,
    val color: Color,
    val shape: Shape = CockpitShapes.regular,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : DelegatingNode(), DrawModifierNode {
            init { delegate(ripple.create(interactionSource)) }
            private val focuses = mutableSetOf<FocusInteraction.Focus>()

            override fun onAttach() {
                coroutineScope.launch {
                    interactionSource.interactions.collect { interaction ->
                        when (interaction) {
                            is FocusInteraction.Focus -> focuses.add(interaction)
                            is FocusInteraction.Unfocus -> focuses.remove(interaction.focus)
                        }
                        invalidateDraw()
                    }
                }
            }

            override fun onDetach() { focuses.clear() }

            override fun ContentDrawScope.draw() {
                drawContent()
                if (focuses.isEmpty()) return
                ring(2.dp.toPx(), 0f, color)
                ring(1.dp.toPx(), 2.dp.toPx(), Color.Black.copy(alpha = .6f))
            }

            /** A [width] stroke along [shape], its outer edge [inset] inside the bounds. */
            private fun ContentDrawScope.ring(width: Float, inset: Float, ink: Color) {
                val edge = inset + width / 2
                val inner = Size((size.width - 2 * edge).coerceAtLeast(0f), (size.height - 2 * edge).coerceAtLeast(0f))
                if (inner.minDimension <= 0f) return
                translate(edge, edge) {
                    drawOutline(shape.createOutline(inner, layoutDirection, this), ink, style = Stroke(width))
                }
            }
        }
}

/**
 * [LocalIndication] with its focus ring drawn along [shape]. Pass the shape a control
 * clips or paints itself with when it is not the regular 4 dp rectangle (pills, discs).
 */
@Composable
fun rememberCtIndication(shape: Shape): Indication {
    val base = LocalIndication.current
    return remember(base, shape) { (base as? ControllerIndication)?.copy(shape = shape) ?: base }
}
