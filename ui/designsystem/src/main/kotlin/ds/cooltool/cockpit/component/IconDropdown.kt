package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.rememberCtIndication
import ds.cooltool.cockpit.theme.CockpitShapes

/**
 * Icon selection field: the same trigger and attached menu as [CtDropdown], but the menu is
 * a table of 48 dp icon cells. A null [selected] (and the optional None cell) means no icon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CtIconDropdown(
    label: String,
    selected: CockpitIcon?,
    icons: List<CockpitIcon>,
    onSelect: (CockpitIcon?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowNone: Boolean = true,
    help: String? = null,
    /** Non-null shows a Reset button inside the trigger, left of the chevron. */
    onReset: (() -> Unit)? = null,
    resetLabel: String = stringResource(R.string.reset_named_default, label),
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    var above by remember { mutableStateOf(false) }
    val r = CockpitShapes.radius
    val triggerShape = attachedTriggerShape(expanded, above)
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, motion.medium(), label = "chevron")
    val chevronColor by animateColorAsState(if (expanded) c.accent else c.fg2, motion.medium(), label = "chevron color")
    // 8 dp below every field and dropdown (maintainer request 2026-12-08), before the column's own gap.
    val none = stringResource(R.string.none)
    val noIcon = stringResource(R.string.no_icon)
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else .45f).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CtText(label, Cockpit.type.fieldLabel, color = c.fg2)
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.field)
                    .onGloballyPositioned { anchorWidth = it.size.width }
                    .clip(triggerShape)
                    // Clickable before the fill and rule: its focus ring draws over the rule, not under it.
                    .clickable(interactionSource = null, indication = rememberCtIndication(triggerShape),
                        enabled = enabled, role = Role.DropdownList) { expanded = !expanded }
                    .background(c.well)
                    .fieldRule(if (expanded) c.accent else c.lineStrong)
                    .semantics {
                        contentDescription = label
                        stateDescription = selected?.name ?: none
                    }
                    .padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (selected != null) CtIcon(selected, null, size = 24.dp, tint = c.accent)
                CtText(selected?.name ?: none, Cockpit.type.body, Modifier.weight(1f), maxLines = 1)
                TriggerEnd(onReset, resetLabel, chevron, chevronColor)
            }
            if (expanded) {
                val position = rememberAttachedMenuPosition { above = it }
                val state = remember { MutableTransitionState(false) }.apply { targetState = true }
                val transition = rememberTransition(state, label = "icon menu")
                val scale by transition.animateFloat({ motion.medium() }, label = "menu scale") { if (it) 1f else .9f }
                val alpha by transition.animateFloat({ motion.medium() }, label = "menu alpha") { if (it) 1f else 0f }
                Popup(
                    popupPositionProvider = position,
                    onDismissRequest = { expanded = false },
                    properties = PopupProperties(focusable = true),
                ) {
                    val menuShape = if (above) RoundedCornerShape(topStart = r, topEnd = r)
                        else RoundedCornerShape(bottomStart = r, bottomEnd = r)
                    Box(Modifier.menuShadowRoom(above)) {
                    BoxWithConstraints(
                        Modifier.width(with(density) { anchorWidth.toDp() })
                            .graphicsLayer {
                                scaleY = scale
                                this.alpha = alpha
                                transformOrigin = TransformOrigin(.5f, if (above) 1f else 0f)
                            }
                            .menuShadow(menuShape)
                            .background(c.surface3, menuShape)
                            .border(1.dp, c.lineStrong, menuShape)
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        // Equal cells across the menu; never below the 48 dp touch target.
                        val columns = (maxWidth / 48.dp).toInt().coerceAtLeast(1)
                        val cell = maxWidth / columns
                        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns) {
                            val cells: List<CockpitIcon?> = (if (allowNone) listOf<CockpitIcon?>(null) else emptyList()) + icons
                            cells.forEach { icon ->
                                val on = icon == selected
                                Box(
                                    Modifier.size(cell).padding(2.dp).clip(Cockpit.shapes.regular)
                                        .background(if (on) c.accentSoft else Color.Transparent)
                                        .then(if (on) Modifier.border(1.dp, c.accent, Cockpit.shapes.regular) else Modifier)
                                        .selectable(on, role = Role.RadioButton) {
                                            expanded = false
                                            onSelect(icon)
                                        }
                                        .semantics { contentDescription = icon?.name ?: noIcon },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (icon != null) CtIcon(icon, null, size = 24.dp, tint = if (on) c.accent else c.fg)
                                    else CtText("—", Cockpit.type.body, color = if (on) c.accent else c.fg3)
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
        if (help != null) CtHelp(help)
    }
}
