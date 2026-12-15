package ds.cooltool.designsystem

import androidx.compose.ui.res.stringResource
import ds.cooltool.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.Elevation
import ds.cooltool.cockpit.effect.elevationShadow
import ds.cooltool.cockpit.effect.topHighlight
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.theme.Cockpit

/** How a constructor card is drawn: in place, lifted under the finger, or lifted over the bin. */
enum class CardLift { None, Lifted, Removing }

/** Provided by the card region around the floating copy of a dragged card. */
val LocalCardLift = compositionLocalOf { CardLift.None }

/**
 * True inside a wrapper that draws the card surface (and its off-sensor dimming) itself, so the
 * surface can change shape while only the content turns.
 */
val LocalCardSurfaceOutside = compositionLocalOf { false }

/**
 * Constructor card surface (mockup `.lcard` / `.gtile`): card gradient, e1 shadow and a
 * 1 dp line ring. Lifted: accent-tinted gradient, 2 dp accent ring, e3 shadow; over
 * the bin the tint and ring turn critical. Tilt and scale belong to the floating layer.
 */
@Composable
fun Modifier.constructorCard(lift: CardLift = LocalCardLift.current): Modifier {
    val c = Cockpit.colors
    val shape = Cockpit.shapes.regular
    return when (lift) {
        CardLift.None -> elevationShadow(Elevation.E1, shape)
            .background(Brush.verticalGradient(listOf(c.cardTop, c.cardBottom)), shape)
            .topHighlight(shape)
            .drawBehind { ring(c.line, 1.dp.toPx()) }
        CardLift.Lifted -> elevationShadow(Elevation.E3, shape)
            .dropShadow(shape, Shadow(0.dp, c.accent, spread = 2.dp))
            .background(Brush.verticalGradient(listOf(lerp(c.surface3, c.accent, .26f), lerp(c.surface2, c.accent, .16f))), shape)
            .topHighlight(shape, .06f)
        CardLift.Removing -> elevationShadow(Elevation.E3, shape)
            .dropShadow(shape, Shadow(0.dp, c.critical, spread = 2.dp))
            .background(lerp(c.surface3, c.critical, .22f), shape)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.ring(color: Color, width: Float) =
    drawRoundRect(color, Offset(width / 2, width / 2), Size(size.width - width, size.height - width),
        CornerRadius(4.dp.toPx()), style = Stroke(width))

/** The vacated slot while a card is lifted (`.is-ghost`): faint accent wash, dashed accent outline. */
@Composable
fun CardGhost(width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    Box(modifier.size(width, height).drawBehind {
        val corner = CornerRadius(4.dp.toPx())
        drawRoundRect(c.accent.copy(alpha = .06f), cornerRadius = corner)
        val s = 1.dp.toPx()
        drawRoundRect(c.accent.copy(alpha = .7f), Offset(s / 2, s / 2), Size(size.width - s, size.height - s), corner,
            style = Stroke(s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
    })
}

/**
 * A drop target, never a disguised button. The bin (`.drop-trash`) fades/scales in while
 * dragging and turns solid critical when hot; the new-row zone lights up only when hovered.
 */
@Composable
fun ConstructorDropZone(
    trash: Boolean, highlighted: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val shown by animateFloatAsState(if (visible) 1f else 0f, motion.medium(), label = "drop zone")
    val hot = highlighted && enabled
    val dropLabel = stringResource(if (trash) R.string.drop_remove else R.string.drop_new_row)
    val heat by animateFloatAsState(if (hot) 1f else 0f, motion.short(), label = "drop heat")
    val tone = if (trash) c.trash else c.accent
    val fill by animateColorAsState(
        when { trash && hot -> c.critical; trash -> tone.copy(alpha = .08f); hot -> c.accentSoft; else -> Color.Transparent },
        motion.short(), label = "drop fill",
    )
    val outline = when { trash && hot -> c.critical; trash -> tone; hot -> c.accent; else -> Color.Transparent }
    Box(modifier.height(48.dp).then(if (visible) Modifier.semantics {
        contentDescription = dropLabel
    } else Modifier), contentAlignment = Alignment.Center) {
        if (shown > 0f) Box(
            (if (trash) Modifier.size(40.dp) else Modifier.fillMaxSize())
                .alpha(shown * if (enabled) 1f else .35f)
                .scale(if (trash) (.85f + .15f * shown) * (1f + .12f * heat) else 1f)
                .drawBehind {
                    val corner = CornerRadius(4.dp.toPx())
                    drawRoundRect(fill, cornerRadius = corner)
                    val s = 1.dp.toPx()
                    if (outline.alpha > 0f) drawRoundRect(outline, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), corner,
                        style = Stroke(s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                },
            contentAlignment = Alignment.Center,
        ) {
            if (trash) CtIcon(CockpitIcon.Trash, null, size = 22.dp, tint = if (hot) c.bg else tone)
        }
    }
}

internal fun dropZoneFill(outline: Color, highlighted: Boolean, enabled: Boolean): Color =
    if (highlighted && enabled) outline else Color.Transparent
