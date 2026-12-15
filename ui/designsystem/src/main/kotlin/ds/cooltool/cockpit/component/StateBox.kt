package ds.cooltool.cockpit.component

import ds.cooltool.cockpit.effect.well
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit

/** Tone of a [CtStateBox]: neutral, stale (dimmed title) or down (critical icon). */
enum class CtStateTone { Normal, Stale, Down }

/**
 * Mockup `.state-box`: a ≥64 dp field-bg box with a 1 dp line ring, a 20 dp icon
 * (critical when [tone] is Down), title + optional subtitle and a [trailing] slot
 * (a chip or an action button). Use [actions] for text actions that belong below the message.
 */
@Composable
fun CtStateBox(
    icon: CockpitIcon,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tone: CtStateTone = CtStateTone.Normal,
    /** Makes the whole box a button and adds a chevron after [trailing]. */
    onClick: (() -> Unit)? = null,
    /** Actions below the text, without reserving horizontal space beside it. */
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    val shape = Cockpit.shapes.regular
    Column(
        modifier.fillMaxWidth().heightIn(min = 64.dp)
            .well(shape, ring = c.line)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(12.dp),
        verticalArrangement = if (actions == null) Arrangement.Center else Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CtIcon(icon, null, size = 20.dp, tint = if (tone == CtStateTone.Down) c.critical else c.fg3)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CtText(title, Cockpit.type.body, color = if (tone == CtStateTone.Stale) c.fg.copy(alpha = .55f) else c.fg)
                if (subtitle != null) CtText(subtitle, Cockpit.type.secondary, color = c.fg2)
            }
            trailing()
            if (onClick != null) CtIcon(CockpitIcon.Chevron, null, Modifier.rotate(-90f), size = 20.dp, tint = c.fg3)
        }
        actions?.invoke(this)
    }
}

/**
 * Recoverable error (load/save/conflict) as a Down [CtStateBox] with one text action,
 * e.g. "Could not save changes." + Retry. Use instead of ad-hoc Text + TextButton pairs.
 */
@Composable
fun CtErrorBox(
    message: String,
    action: String? = null,
    onAction: () -> Unit = {},
    modifier: Modifier = Modifier,
    actionEnabled: Boolean = true,
) {
    CtStateBox(CockpitIcon.Alert, message, modifier, tone = CtStateTone.Down) {
        if (action != null) CtButton(action, onAction, style = CtButtonStyle.Borderless,
            shape = CtButtonShape.Pill, enabled = actionEnabled)
    }
}

/**
 * Indeterminate loading spinner in accent on a line-colored track (32 dp, 3 dp stroke).
 *
 * The indicator is pinned to a square [requiredSize]: the arc is drawn into the
 * canvas bounds, so any non-square size (e.g. a height-only cap, or a caller's
 * fillMaxWidth) turns it into an ellipse that wobbles off-centre while spinning.
 * Outer [modifier] constraints size the 48 dp slot; the circle stays centred in it.
 */
@Composable
fun CtLoading(modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    Box(modifier.padding(8.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            Modifier.requiredSize(32.dp),
            color = c.accent, trackColor = c.line, strokeWidth = 3.dp,
        )
    }
}
