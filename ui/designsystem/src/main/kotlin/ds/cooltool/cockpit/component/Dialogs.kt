package ds.cooltool.cockpit.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ds.cooltool.cockpit.effect.Elevation
import ds.cooltool.cockpit.effect.elevationShadow
import ds.cooltool.cockpit.effect.topHighlight
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion

/**
 * Cockpit dialog (mockup `.dialog`): surface-2 card, e3 + strong ring, title, body and a
 * right-aligned action row; enters by scaling from .94 while fading (240 ms).
 * The platform dialog supplies the scrim, back handling and focus trapping.
 */
@Composable
fun CtDialog(
    onDismissRequest: () -> Unit,
    title: String,
    actions: @Composable RowScope.() -> Unit,
    header: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(onDismissRequest) {
        val c = Cockpit.colors
        val motion = Cockpit.motion
        val enter = remember { Animatable(if (motion.reduced) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, motion.tween(240, CockpitMotion.EaseOut)) }
        val shape = Cockpit.shapes.large
        Column(
            Modifier.widthIn(max = 340.dp).fillMaxWidth()
                .graphicsLayer {
                    alpha = enter.value
                    val s = .94f + .06f * enter.value
                    scaleX = s; scaleY = s
                }
                .elevationShadow(Elevation.E3, shape)
                .background(c.surface2, shape)
                .topHighlight(shape, .06f)
                .border(1.dp, c.lineStrong, shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // [header] replaces the plain title row (e.g. a brand lockup); [title] then
            // remains its accessible name.
            if (header != null) Box(Modifier.semantics(mergeDescendants = true) {
                heading(); contentDescription = title
            }) { header() }
            else CtText(title, Cockpit.type.title, Modifier.semantics { heading() })
            CompositionLocalProvider(LocalRowContentPadding provides 0.dp) { content() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = actions)
        }
    }
}

/** Popup menu (mockup `.menu-pop`): surface-3, e3, strong ring, 48 dp items. */
@Composable
fun CtMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Cockpit.colors
    DropdownMenu(
        expanded, onDismissRequest, modifier.widthIn(min = 200.dp), offset = offset,
        shape = Cockpit.shapes.regular, containerColor = c.surface3,
        tonalElevation = 0.dp, shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.lineStrong),
        content = content,
    )
}

/** One `.dd-opt` menu row: optional leading icon, label. */
@Composable
fun CtMenuItem(text: String, onClick: () -> Unit, icon: CockpitIcon? = null, enabled: Boolean = true, critical: Boolean = false) {
    val c = Cockpit.colors
    val tint = if (critical) c.critical else c.fg
    Row(
        Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.touch)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else .38f)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) CtIcon(icon, null, size = 20.dp, tint = if (critical) c.critical else c.fg3)
        CtText(text, Cockpit.type.body, Modifier.weight(1f), color = tint, maxLines = 1)
    }
}

/** Spacer-free helper so callers can place a [Box] filler in action rows. */
@Composable
fun RowScope.CtDialogSpacer() = Box(Modifier.weight(1f))
