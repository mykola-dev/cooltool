package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.rememberCtIndication
import ds.cooltool.cockpit.theme.CockpitShapes

/**
 * A dropdown choice; [fontFamily] shows its label in that family (a font picker previews each font).
 * [badge] is a [CtChip] after the label, such as what the choice needs (Shell Link).
 */
data class CtOption<T>(
    val value: T, val label: String, val icon: CockpitIcon? = null, val enabled: Boolean = true,
    val fontFamily: androidx.compose.ui.text.font.FontFamily? = null,
    val badge: String? = null,
)

/**
 * The end of a dropdown trigger: an optional Reset icon button (shown only while [onReset] is
 * non-null, i.e. while there is something to reset) left of the chevron. A tap on Reset resets;
 * anywhere else on the trigger opens or closes the menu.
 */
@Composable
internal fun TriggerEnd(onReset: (() -> Unit)?, resetLabel: String, chevron: Float, chevronColor: Color) {
    if (onReset != null) CtResetButton(resetLabel, onReset)
    CtIcon(CockpitIcon.Chevron, null, Modifier.rotate(chevron), size = 20.dp, tint = chevronColor)
}

private fun ds.cooltool.cockpit.theme.CtTextStyle.withFamily(family: androidx.compose.ui.text.font.FontFamily?) =
    if (family == null) this else copy(style = style.copy(fontFamily = family))

/** Room inside the popup window for the menu shadow: the window clips anything drawn outside it. */
internal val MenuShadowRoom = 14.dp

/** Shadow room on the sides and the free edge; none on the edge attached to the trigger. */
internal fun Modifier.menuShadowRoom(above: Boolean): Modifier = padding(
    start = MenuShadowRoom, end = MenuShadowRoom,
    top = if (above) MenuShadowRoom else 0.dp, bottom = if (above) 0.dp else MenuShadowRoom,
)

/** Soft shadow that fits inside [MenuShadowRoom]. */
internal fun Modifier.menuShadow(shape: Shape): Modifier =
    dropShadow(shape, Shadow(10.dp, Color.Black, offset = DpOffset(0.dp, 3.dp), alpha = .6f))

/**
 * Below the anchor when it fits, otherwise above; the menu is as wide as the anchor and the
 * popup adds [roomPx] of shadow room on its sides (see [menuShadowRoom]). [revision] is read
 * on every placement so the popup is placed again when it changes (see [rememberAttachedMenuPosition]).
 */
internal class AttachedMenuPosition(
    private val roomPx: Int,
    private val revision: () -> Int = { 0 },
    private val onSide: (above: Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        revision()
        val below = anchorBounds.bottom + popupContentSize.height <= windowSize.height
        val roomAbove = anchorBounds.top - popupContentSize.height >= 0
        val above = !below && roomAbove
        onSide(above)
        val y = if (above) anchorBounds.top - popupContentSize.height
            else minOf(anchorBounds.bottom, windowSize.height - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(anchorBounds.left - roomPx, y)
    }
}

/**
 * The attached menu's position. Opening a focusable menu hides the keyboard, which grows the
 * visible window without moving the anchor, and a popup is only placed again when its anchor
 * moves: this places it again on every keyboard inset change and once more after it settles.
 * Call it from the anchor's composition, not inside the popup.
 */
@Composable
internal fun rememberAttachedMenuPosition(onSide: (above: Boolean) -> Unit): PopupPositionProvider {
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val revision = remember { mutableIntStateOf(0) }
    LaunchedEffect(ime, density) {
        snapshotFlow { ime.getBottom(density) }.collectLatest {
            revision.intValue++
            // The visible window frame can follow the last inset frame; place the menu once more.
            repeat(2) { withFrameNanos { } }
            delay(120)
            revision.intValue++
        }
    }
    val room = with(density) { MenuShadowRoom.roundToPx() }
    return remember(room) { AttachedMenuPosition(room, { revision.intValue }, onSide) }
}

/** An attached trigger's shape: rounded only on the outer corners of the trigger/menu pair while open. */
internal fun attachedTriggerShape(expanded: Boolean, above: Boolean): Shape {
    val r = CockpitShapes.radius
    return when {
        !expanded -> CockpitShapes.regular
        above -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
        else -> RoundedCornerShape(topStart = r, topEnd = r)
    }
}

/** The 2 dp rule along a field's bottom edge (the seam to an attached menu below). */
internal fun Modifier.fieldRule(color: Color): Modifier = drawWithContent {
    drawContent()
    val px = 1.dp.toPx()
    drawRect(color, Offset(0f, size.height - 2 * px), Size(size.width, 2 * px))
}

/**
 * Cockpit selection field. The label sits above a 56 dp trigger; the open menu is
 * attached under the trigger, rounded only on the outer corners of the pair, drops in with scaleY .9 → 1 and a fade
 * over 240 ms, marks the selection with a check and supports arrows/Enter/Escape.
 */
@Composable
fun <T> CtDropdown(
    label: String,
    selected: T,
    options: List<CtOption<T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    help: String? = null,
    maxMenuHeight: Dp = 320.dp,
    /** Non-null shows a Reset button inside the trigger, left of the chevron. */
    onReset: (() -> Unit)? = null,
    resetLabel: String = stringResource(R.string.reset_named_default, label),
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    var expanded by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    var above by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.value == selected }
    // Open: the trigger and the attached menu read as one box, rounded only on the outer corners.
    val shape = attachedTriggerShape(expanded, above)
    val chevron by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, motion.medium(), label = "chevron")
    val chevronColor by animateColorAsState(if (expanded) c.accent else c.fg2, motion.medium(), label = "chevron color")

    // 8 dp below every field and dropdown (maintainer request 2026-12-08), before the column's own gap.
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else .45f).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CtText(label, Cockpit.type.fieldLabel, color = c.fg2)
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.field)
                    .onGloballyPositioned { anchorWidth = it.size.width }
                    .clip(shape)
                    // Clickable before the fill and rule: its focus ring draws over the rule, not under it.
                    .clickable(interactionSource = null, indication = rememberCtIndication(shape),
                        enabled = enabled, role = Role.DropdownList) { expanded = !expanded }
                    .background(c.well)
                    .fieldRule(if (expanded) c.accent else c.lineStrong)
                    .semantics {
                        contentDescription = label
                        stateDescription = current?.label ?: ""
                    }
                    .padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                current?.icon?.let { CtIcon(it, null, size = 20.dp, tint = c.accent) }
                CtText(current?.label ?: "", Cockpit.type.body.withFamily(current?.fontFamily), Modifier.weight(1f), maxLines = 1)
                current?.badge?.let { CtChip(it) }
                TriggerEnd(onReset, resetLabel, chevron, chevronColor)
            }
            if (expanded) AttachedOptionsMenu(options, selected, anchorWidth, maxMenuHeight, { above = it },
                { expanded = false }) { expanded = false; onSelect(it) }
        }
        if (help != null) CtHelp(help)
    }
}

/**
 * The menu attached under (or above) its trigger, as wide as [anchorWidthPx]: drops in with
 * scaleY .9 → 1 and a fade, marks [selected] with a check and supports arrows/Enter/Escape.
 * Shared by [CtDropdown] and [CtComboField]; [onSide] reports whether it opened above.
 */
@Composable
internal fun <T> AttachedOptionsMenu(
    options: List<CtOption<T>>, selected: T?, anchorWidthPx: Int, maxMenuHeight: Dp,
    onSide: (Boolean) -> Unit, onDismiss: () -> Unit, onSelect: (T) -> Unit,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val density = LocalDensity.current
    val r = CockpitShapes.radius
    var above by remember { mutableStateOf(false) }
    val position = rememberAttachedMenuPosition { above = it; onSide(it) }
    val state = remember { MutableTransitionState(false) }.apply { targetState = true }
    val transition = rememberTransition(state, label = "menu")
    val scale by transition.animateFloat({ motion.medium() }, label = "menu scale") { if (it) 1f else .9f }
    val alpha by transition.animateFloat({ motion.medium() }, label = "menu alpha") { if (it) 1f else 0f }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val menuShape = if (above) RoundedCornerShape(topStart = r, topEnd = r)
            else RoundedCornerShape(bottomStart = r, bottomEnd = r)
        var active by remember { mutableIntStateOf(options.indexOfFirst { it.value == selected }.coerceAtLeast(0)) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Box(Modifier.menuShadowRoom(above)) {
        Column(
            Modifier.width(with(density) { anchorWidthPx.toDp() })
                .graphicsLayer {
                    scaleY = scale
                    this.alpha = alpha
                    transformOrigin = TransformOrigin(.5f, if (above) 1f else 0f)
                }
                .menuShadow(menuShape)
                .background(c.surface3, menuShape)
                .border(1.dp, c.lineStrong, menuShape)
                .heightIn(max = maxMenuHeight)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> active = (active + 1) % options.size
                        Key.DirectionUp -> active = (active - 1 + options.size) % options.size
                        Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> options[active].takeIf { it.enabled }?.let {
                            onSelect(it.value)
                        }
                        Key.Escape -> onDismiss()
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .focusable(),
        ) {
            options.forEachIndexed { i, option ->
                val on = option.value == selected
                val intoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                LaunchedEffect(active) { if (i == active) intoView.bringIntoView() }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .bringIntoViewRequester(intoView)
                        .background(
                            when {
                                on -> c.accentSoft
                                i == active -> Color.White.copy(alpha = .06f)
                                else -> Color.Transparent
                            },
                        )
                        .drawWithContent {
                            drawContent()
                            if (i == active) drawRect(c.accent, size = Size(4.dp.toPx(), size.height))
                        }
                        .selectable(on, enabled = option.enabled, role = Role.RadioButton) { onSelect(option.value) }
                        .alpha(if (option.enabled) 1f else .38f)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    option.icon?.let { CtIcon(it, null, size = 20.dp, tint = if (on) c.accent else c.fg3) }
                    CtText(option.label, Cockpit.type.body.withFamily(option.fontFamily), Modifier.weight(1f), color = if (on) c.accent else c.fg)
                    option.badge?.let { CtChip(it) }
                    CtIcon(CockpitIcon.Check, null, Modifier.alpha(if (on) 1f else 0f), size = 20.dp, tint = c.accent)
                }
            }
        }
        }
    }
}
