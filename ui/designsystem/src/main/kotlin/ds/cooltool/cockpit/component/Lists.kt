package ds.cooltool.cockpit.component

import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.effect.well
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit

/** 40 dp icon tile of list rows (`.tile-icon`, Cockpit: hairline ring, accent glyph). */
@Composable
fun CtTileIcon(icon: CockpitIcon, modifier: Modifier = Modifier, off: Boolean = false,
               size: androidx.compose.ui.unit.Dp = 40.dp, tint: Color? = null) {
    val c = Cockpit.colors
    Box(
        modifier.size(size).well(Cockpit.shapes.regular),
        contentAlignment = Alignment.Center,
    ) { CtIcon(icon, null, size = size * .55f, tint = if (off) c.fg3 else tint ?: c.accent) }
}

/**
 * 72 dp list row (`.list-row`): icon tile, title/subtitle, optional live value and a
 * chevron (unless ![chevron]) in a full-width clickable row with an independent [trailing] control
 * (usually a [CtSwitch]). A 1 dp line separates rows unless [last]. [onLongClick] adds a
 * long-press action (labelled [longClickLabel] for accessibility services) to the main area.
 */
@Composable
fun CtListRow(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    icon: CockpitIcon? = null,
    /** Icon color instead of the accent (a sensor's own color); ignored while [off]. */
    iconTint: Color? = null,
    /** In place of [title]'s text: a caller's own one-line content, e.g. a name that scrolls when it does not fit. */
    titleContent: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    /** In place of [subtitle]: a caller's own one-line content, e.g. text that scrolls when it does not fit. */
    subtitleContent: (@Composable () -> Unit)? = null,
    value: String? = null,
    /** Overrides the value color, e.g. [ds.cooltool.cockpit.theme.CockpitColors.critical] for an error. */
    valueColor: Color? = null,
    off: Boolean = false,
    enabled: Boolean = true,
    last: Boolean = false,
    chevron: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    valueLoading: Boolean = false,
    reserveValueSpace: Boolean = false,
    /** Optional status content in place of the value; can grow beyond the reserved readout width. */
    valueContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    Row(
        modifier.ctFullWidthContent().fillMaxWidth().heightIn(min = Cockpit.sizes.listRow)
            .drawWithContent {
                drawContent()
                if (!last) drawRect(c.line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            }
            .then(when {
                onClick != null && onLongClick != null -> Modifier.combinedClickable(enabled = enabled, role = Role.Button,
                    onLongClickLabel = longClickLabel, onLongClick = onLongClick, onClick = onClick)
                onClick != null -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                else -> Modifier
            })
            .padding(horizontal = LocalRowContentPadding.current),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = Cockpit.sizes.listRow)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) CtTileIcon(icon, off = off, tint = iconTint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (titleContent != null) titleContent()
                else CtText(title, Cockpit.type.body, color = if (off) c.fg2 else c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitleContent != null) subtitleContent()
                else if (subtitle != null) CtText(subtitle, Cockpit.type.secondary, color = c.fg2, maxLines = 2)
            }
            if (reserveValueSpace || valueLoading || valueContent != null) {
                val width = with(LocalDensity.current) { Cockpit.type.data.style.fontSize.toDp() * 5.4f }
                Box(if (valueContent == null) Modifier.width(width) else Modifier.widthIn(min = width),
                    contentAlignment = Alignment.CenterEnd) {
                    if (valueContent != null) valueContent()
                    else if (valueLoading) CtReadoutLoading()
                    else CtText(value.orEmpty(), Cockpit.type.data, color = if (off) c.fg3 else valueColor ?: c.fg,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else if (value != null) CtText(value, Cockpit.type.data, color = if (off) c.fg3 else valueColor ?: c.fg, maxLines = 1)
            if (onClick != null && chevron) CtIcon(CockpitIcon.Chevron, null, Modifier.rotate(-90f), size = 20.dp, tint = c.fg3)
        }
        trailing()
    }
}
