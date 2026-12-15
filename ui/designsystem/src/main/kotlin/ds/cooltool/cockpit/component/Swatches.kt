package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.checkerboard
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit

/**
 * Color sample (`.swatch`): alpha checkerboard under the color, 1 dp brightness-aware ring and a
 * soft drop shadow outside, a top highlight and bottom shade inside.
 */
@Composable
fun CtSwatch(color: Color, modifier: Modifier = Modifier, size: Dp = 48.dp, shape: Shape = CircleShape) {
    Box(modifier.size(size).padding(4.dp).swatchSurface(color, shape))
}

@Composable
private fun Modifier.swatchSurface(color: Color, shape: Shape): Modifier {
    val c = Cockpit.colors
    // Match the visible sample, including its checkerboard when translucent. Keep the
    // existing finish for bright colors without a pale rim or harsh glint on black.
    val visible = color.compositeOver(lerp(c.checkerDark, c.checkerLight, .5f))
    val brightness = maxOf(visible.red, visible.green, visible.blue)
    val ring = lerp(Color.Black, c.lineStrong, brightness)
    val highlightAlpha = .25f * brightness
    return this
            .dropShadow(shape, Shadow(6.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .5f))
            .dropShadow(shape, Shadow(0.dp, ring, spread = 1.dp))
            .clip(shape)
            .then(if (color.alpha < 1f) Modifier.checkerboard(c.checkerDark, c.checkerLight, 6.dp) else Modifier)
            .background(color)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val highlight = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = highlightAlpha),
                    .45f to Color.Transparent,
                    1f to Color.Transparent,
                )
                // Draw continuous geometry instead of zero-radius inner-shadow masks,
                // which can leave segmented bright edges around very dark samples.
                onDrawWithContent {
                    drawContent()
                    drawOutline(outline, highlight, style = Stroke(2.dp.toPx()))
                }
            }
            .innerShadow(shape, Shadow(3.dp, Color.Black, offset = DpOffset(0.dp, (-2).dp), alpha = .25f))
}

/**
 * Circular palette sample with the same surface as [CtSwatch]; [selected] adds a
 * background gap and a 2 dp accent ring outside. Optional [content] supports the add button.
 */
@Composable
fun CtPaletteSwatch(
    color: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    val shape = CircleShape
    Box(
        modifier.drawBehind {
            if (selected) drawCircle(c.accent, radius = (size.minDimension / 2f - 1.dp.toPx()).coerceAtLeast(0f),
                style = Stroke(2.dp.toPx()))
        }.padding(4.dp)
            .swatchSurface(color, shape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Color setting row (`.color-row`): title with the ARGB hex underneath and a trailing
 * swatch; the whole 56 dp row opens the chooser. The swatch grows slightly on press.
 */
@Composable
fun CtColorRow(
    title: String,
    color: Color,
    hex: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    clickLabel: String? = null,
    /** Reset-to-default icon button left of the swatch; [resetEnabled] false when already default. */
    onReset: (() -> Unit)? = null,
    resetEnabled: Boolean = true,
    /** Leading glyph in the title color, vertically centred against title and hex. */
    icon: CockpitIcon? = null,
    /** Optional description under the row; takes no space when null. */
    help: String? = null,
) = Column(modifier.ctFullWidthContent()) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val grow by animateFloatAsState(if (pressed) 1.06f else 1f, Cockpit.motion.short(), label = "swatch press")
    Row(
        Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.row)
            .clickable(interaction, androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = LocalRowContentPadding.current)
            .alpha(if (enabled) 1f else .5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) CtIcon(icon, null, size = 20.dp)
        // `.row-text { gap: 2px }`
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CtText(title, Cockpit.type.body)
            CtText(hex, Cockpit.type.data, color = Cockpit.colors.fg2, maxLines = 1)
        }
        if (onReset != null) CtResetButton(stringResource(R.string.reset_named_default, title),
            onReset, Modifier.widthIn(min = 48.dp), enabled = enabled && resetEnabled)
        CtSwatch(color, Modifier.scale(grow))
    }
    CtDescription(help, horizontal = LocalRowContentPadding.current, pull = 4.dp)
}
