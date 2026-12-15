package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import ds.cooltool.cockpit.theme.CockpitMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import java.util.Locale

/** Section heading: tracked uppercase title, optional accent `· N` count and trailing action. */
@Composable
fun CtSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    center: (@Composable () -> Unit)? = null,
    action: @Composable RowScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    val type = Cockpit.type
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Row(Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            val text = buildAnnotatedString {
                append(title.uppercase(Locale.getDefault()))
                if (count != null) withStyle(SpanStyle(color = c.accent, fontFamily = type.data.style.fontFamily,
                    fontSize = type.data.style.fontSize, letterSpacing = 0.sp)) { append(" · $count") }
            }
            androidx.compose.material3.Text(
                text, Modifier.then(if (center == null) Modifier.weight(1f) else Modifier).semantics { heading() },
                style = type.section.style, color = c.fg2, maxLines = 1,
            )
            if (center != null) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { center() }
            action()
        }
    }
}

/**
 * A section heading that shows or hides its section. The whole row is the toggle, and its
 * touch area reaches over the page gutters and the column gaps around it ([reach]) without
 * moving the title. The trailing grey plus turns into a minus while [expanded].
 */
@Composable
fun CtCollapsibleSectionHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    reach: Dp = 8.dp,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val progress by animateFloatAsState(if (expanded) 1f else 0f, motion.tween(CockpitMotion.MEDIUM), label = "sectionToggle")
    val expandedState = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Row(
        modifier.ctFullWidthContent().fillMaxWidth()
            .layout { measurable, constraints ->
                val extra = reach.roundToPx()
                val placeable = measurable.measure(constraints.copy(
                    minHeight = constraints.minHeight + extra * 2,
                    maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + extra * 2 else constraints.maxHeight,
                ))
                layout(placeable.width, placeable.height - extra * 2) { placeable.placeRelative(0, -extra) }
            }
            .toggleable(expanded, role = Role.Button, onValueChange = { onToggle() })
            .semantics { stateDescription = expandedState }
            .padding(horizontal = LocalRowContentPadding.current, vertical = reach)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text(
            title.uppercase(Locale.getDefault()), Modifier.weight(1f).semantics { heading() },
            style = Cockpit.type.section.style, color = c.fg2, maxLines = 1,
        )
        // The sign is set in the heading's own grey type, quieter than the accent add buttons;
        // the plus turns half a turn while it cross-fades into the minus.
        Box(Modifier.size(48.dp).graphicsLayer { rotationZ = progress * 180f }, contentAlignment = Alignment.Center) {
            listOf("+" to 1f - progress, "−" to progress).forEach { (sign, alpha) ->
                androidx.compose.material3.Text(sign, Modifier.graphicsLayer { this.alpha = alpha }.clearAndSetSemantics { },
                    style = Cockpit.type.section.style, color = c.fg2, maxLines = 1)
            }
        }
    }
}

/**
 * The body of a [CtCollapsibleSectionHeader]'s section: grows open and folds shut (instant with
 * reduced motion). Its items keep the settings column's gap between them.
 */
@Composable
fun CtCollapsibleSection(expanded: Boolean, spacing: Dp = 8.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val motion = Cockpit.motion
    val inset = LocalRowContentPadding.current
    AnimatedVisibility(
        expanded,
        modifier.ctFullWidthContent().fillMaxWidth(),
        enter = expandVertically(motion.tween(CockpitMotion.MEDIUM), expandFrom = Alignment.Top) + fadeIn(motion.tween(CockpitMotion.MEDIUM)),
        exit = shrinkVertically(motion.tween(CockpitMotion.SHORT), shrinkTowards = Alignment.Top) + fadeOut(motion.tween(CockpitMotion.SHORT)),
    ) {
        // Its own column so full-width rows inside still reach the page edges.
        CtSettingsColumn(Modifier.fillMaxWidth(), horizontalPadding = inset, verticalPadding = 0.dp, spacing = spacing, content = content)
    }
}

/** Quiet second-level heading inside a section. */
@Composable
fun CtSubheader(title: String, modifier: Modifier = Modifier) {
    CtText(title, Cockpit.type.fieldLabel, modifier.semantics { heading() }, color = Cockpit.colors.fg2)
}

/** Supporting caption text. */
@Composable
fun CtHelp(text: String, modifier: Modifier = Modifier) {
    CtText(text, Cockpit.type.caption, modifier, color = Cockpit.colors.fg3)
}

/**
 * A component's optional description: nothing at all without [help]; otherwise the caption right under
 * the component (its 4 dp gap is the caller's) and the component's 8 dp bottom spacing after it, so the
 * text reads as part of the component above. Rows pass their [horizontal] content padding and [pull]
 * the caption up into the empty height of their minimum touch target.
 */
@Composable
fun CtDescription(help: String?, modifier: Modifier = Modifier, horizontal: Dp = 0.dp, pull: Dp = 0.dp) {
    if (help != null) CtHelp(help, modifier.pullUp(pull).padding(start = horizontal, end = horizontal, bottom = 8.dp))
}

/** Moves the content up by [pull] and gives that height back to the layout below. */
private fun Modifier.pullUp(pull: Dp) = if (pull == 0.dp) this else layout { measurable, constraints ->
    val px = pull.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

/**
 * Several components that share one description (e.g. a minimum and maximum field side by side):
 * [help] sits right under [content], as close as a single field's own description, and the group
 * ends with the usual 8 dp. Without [help] it is just [content].
 */
@Composable
fun CtDescribed(help: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (help == null) { Box(modifier) { content() }; return }
    androidx.compose.foundation.layout.Column(modifier) {
        content()
        // Fields end with 8 dp of their own; the shared caption moves up into it, to their 4 dp gap.
        CtDescription(help, pull = 4.dp)
    }
}

enum class CtDividerStyle { Groove, Plain }

/**
 * Section divider. Groove = dark line over a faint light line. [bleed] extends it
 * beyond the parent's horizontal padding (full-bleed page dividers).
 */
@Composable
fun CtDivider(modifier: Modifier = Modifier, style: CtDividerStyle = CtDividerStyle.Groove, bleed: Dp = 0.dp) {
    val c = Cockpit.colors
    Canvas(
        modifier.padding(vertical = 8.dp).fillMaxWidth().height(2.dp).layout { measurable, constraints ->
            val extra = (bleed * 2).roundToPx()
            val width = constraints.maxWidth + extra
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-extra / 2, 0) }
        },
    ) {
        val px = 1.dp.toPx()
        if (style == CtDividerStyle.Plain) drawRect(c.line, size = Size(size.width, px))
        else {
            drawRect(Color.Black.copy(alpha = .55f), size = Size(size.width, px))
            drawRect(Color.White.copy(alpha = .06f), Offset(0f, px), Size(size.width, px))
        }
    }
}

/** Groove divider with a centered tracked label ("Danger zone"). */
@Composable
fun CtLabeledDivider(label: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CtDivider(Modifier.weight(1f))
        CtText(label, Cockpit.type.nav, color = Cockpit.colors.fg3)
        CtDivider(Modifier.weight(1f))
    }
}
