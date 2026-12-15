package ds.cooltool.cockpit.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.Elevation
import ds.cooltool.cockpit.effect.elevationShadow
import ds.cooltool.cockpit.effect.topHighlight
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitShapes

enum class CtButtonStyle { Borderless, Outline, Surface, Accent, Critical }

/** Rect = 48 dp beside rectangular fields; Pill = 40 dp visual, 48 dp touch, for action bars. */
enum class CtButtonShape { Rect, Pill }

/**
 * Cockpit text button. Keep text on transaction actions (Apply/Cancel/Test);
 * prefer [CtIconButton] for compact add/delete/edit/reset actions.
 */
@Composable
fun CtButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CtButtonStyle = CtButtonStyle.Outline,
    shape: CtButtonShape = CtButtonShape.Rect,
    enabled: Boolean = true,
    icon: CockpitIcon? = null,
    /** Visible height override, e.g. 56 dp to sit beside a [CtTextField] box. */
    height: androidx.compose.ui.unit.Dp? = null,
) {
    val c = Cockpit.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val outline: Shape = if (shape == CtButtonShape.Pill) CockpitShapes.pill else CockpitShapes.regular
    val content = when (style) {
        CtButtonStyle.Borderless -> c.accent
        CtButtonStyle.Outline -> if (pressed) c.accent else c.fg
        CtButtonStyle.Surface -> c.fg
        CtButtonStyle.Accent -> c.onAccent
        CtButtonStyle.Critical -> c.critical
    }
    val color by animateColorAsState(content, Cockpit.motion.short(), label = "button content")
    val lift by animateDpAsState(if (pressed && enabled) 1.dp else 0.dp, Cockpit.motion.short(), label = "button press")
    val surface = when (style) {
        CtButtonStyle.Borderless -> Modifier.background(if (pressed) c.accentSoft else Color.Transparent, outline)
        CtButtonStyle.Outline -> Modifier
            .background(if (pressed) c.accentSoft else Color.Transparent, outline)
            .border(1.dp, if (pressed) c.accent else c.lineStrong, outline)
        CtButtonStyle.Critical -> Modifier
            .background(if (pressed) c.critical.copy(alpha = .14f) else Color.Transparent, outline)
            .border(1.dp, if (pressed) c.critical else c.critical.copy(alpha = .55f), outline)
        CtButtonStyle.Surface -> if (pressed) {
            Modifier.background(Brush.verticalGradient(listOf(c.surface2, c.surface3)), outline)
                .innerShadow(outline, Shadow(4.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .4f))
        } else {
            Modifier.elevationShadow(Elevation.E1, outline)
                .background(Brush.verticalGradient(listOf(c.surface3, c.surface2)), outline)
                .topHighlight(outline)
        }
        // Match the selected segmented control: yellow ink and a bright top edge,
        // without the dark ring around the button face.
        CtButtonStyle.Accent -> Modifier
                .then(if (pressed) Modifier else Modifier.dropShadow(outline,
                    Shadow(6.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .45f)))
                .background(Brush.verticalGradient(listOf(c.accentStrong, c.accent)), outline)
                .topHighlight(outline, alpha = .35f)
    }
    val pill = shape == CtButtonShape.Pill
    Box(
        modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .38f),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.offset { IntOffset(0, lift.roundToPx()) }
                .heightIn(min = height ?: if (pill) 40.dp else 48.dp)
                .then(surface)
                .clip(outline)
                .clickable(interaction, ds.cooltool.cockpit.theme.rememberCtIndication(outline), enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = if (style == CtButtonStyle.Borderless) 12.dp else if (pill) 20.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) CtIcon(icon, null, size = 20.dp, tint = color)
            CtText(text, Cockpit.type.button, color = color, maxLines = 1)
        }
    }
}

/** 48 dp icon-only action with a 24 dp glyph and a required accessibility label. */
@Composable
fun CtIconButton(
    icon: CockpitIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    tint: Color? = null,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    content: @Composable RowScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val target = when {
        tint != null -> tint
        pressed -> c.accent
        accent -> c.accent
        else -> c.fg2
    }
    val color by animateColorAsState(target, Cockpit.motion.short(), label = "icon button")
    Row(
        modifier.heightIn(min = 48.dp)
            .clip(CockpitShapes.regular)
            .clickable(interaction, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .alpha(if (enabled) 1f else .35f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides color) { content() }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            CtIcon(icon, null, size = iconSize, tint = color)
        }
    }
}

/**
 * Reset-to-default action: accent ("charged") while there is something to reset, disabled once
 * the value is the default. Every reset button uses it, like the Vernier's own reset.
 */
@Composable
fun CtResetButton(contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    CtIconButton(ds.cooltool.cockpit.icon.CockpitIcon.Reset, contentDescription, onClick, modifier,
        enabled = enabled, accent = enabled)
