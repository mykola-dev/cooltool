package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitShapes

/**
 * Cockpit text field (mockup `.tf`, Cockpit variant): tracked uppercase label above a
 * 56 dp field-bg box whose 2 dp bottom rule is strong-line at rest, accent while
 * focused and critical when [error] is set; help or error caption below.
 */
@Composable
fun CtTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    help: String? = null,
    error: String? = null,
    mono: Boolean = false,
    unit: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    /** Actions beside the field box (e.g. a reset icon button), outside the input. */
    trailing: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    /** Clear (×) at the end of the field box while there is text; by default it empties the field. */
    onClear: (() -> Unit)? = { onValueChange("") },
    /** Optional reset button in place of the clear button while the field is empty: fills in the default. */
    onRestore: (() -> Unit)? = null,
) = CtTextFieldFrame(value, label, modifier, enabled, help, error, mono, unit, placeholder, trailing, onClear, onRestore) { fieldModifier, style, interaction, decoration ->
    BasicTextField(value, onValueChange, fieldModifier, enabled = enabled, singleLine = singleLine, textStyle = style,
        cursorBrush = SolidColor(Cockpit.colors.accent), interactionSource = interaction,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, decorationBox = decoration)
}

/** [CtTextField] with an explicit selection, for callers that insert text at the cursor. */
@Composable
fun CtTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    help: String? = null,
    error: String? = null,
    mono: Boolean = false,
    unit: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    /** Clear (×) at the end of the field box while there is text; by default it empties the field. */
    onClear: (() -> Unit)? = { onValueChange(TextFieldValue("")) },
    /** Optional reset button in place of the clear button while the field is empty: fills in the default. */
    onRestore: (() -> Unit)? = null,
) = CtTextFieldFrame(value.text, label, modifier, enabled, help, error, mono, unit, placeholder, trailing, onClear, onRestore) { fieldModifier, style, interaction, decoration ->
    BasicTextField(value, onValueChange, fieldModifier, enabled = enabled, singleLine = singleLine, textStyle = style,
        cursorBrush = SolidColor(Cockpit.colors.accent), interactionSource = interaction,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, decorationBox = decoration)
}

@Composable
private fun CtTextFieldFrame(
    value: String, label: String, modifier: Modifier, enabled: Boolean, help: String?, error: String?,
    mono: Boolean, unit: String?, placeholder: String?,
    trailing: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)?,
    onClear: (() -> Unit)?,
    onRestore: (() -> Unit)?,
    /** Combo fields: the box shape (flat where a menu attaches), an icon at its end and the attached menu. */
    boxShape: androidx.compose.ui.graphics.Shape? = null,
    /** Combo fields: the menu is open, so the rule reads as the accent seam like [CtDropdown]. */
    expanded: Boolean = false,
    endIcon: (@Composable () -> Unit)? = null,
    attached: (@Composable (anchorWidthPx: Int) -> Unit)? = null,
    field: @Composable (Modifier, TextStyle, MutableInteractionSource, @Composable (@Composable () -> Unit) -> Unit) -> Unit,
) {
    val c = Cockpit.colors
    val type = Cockpit.type
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val rule = when { error != null -> c.critical; focused || expanded -> c.accent; else -> c.lineStrong }
    val textStyle: TextStyle = if (mono) type.data.style.copy(fontSize = 16.sp, lineHeight = 24.sp, color = c.fg)
        else type.body.style.copy(color = c.fg)
    // 8 dp below every field and dropdown (maintainer request 2026-12-08), before the column's own gap.
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else .45f).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CtText(label, type.fieldLabel, color = c.fg2)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        field(
            Modifier.weight(1f).semantics {
                contentDescription = label
                if (error != null) error(error)
            }.then(if (ds.cooltool.cockpit.theme.isTelevision) Modifier.remoteEditGate(enabled, focused) else Modifier),
            textStyle, interaction,
        ) { inner ->
                var anchorWidth by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                val shape = boxShape ?: Cockpit.shapes.regular
                Box {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.field)
                        .onGloballyPositioned { anchorWidth = it.size.width }
                        .clip(shape)
                        .background(c.well)
                        .fieldRule(rule)
                        .then(if (!expanded && (focused || error != null)) Modifier.border(1.dp, c.line, shape) else Modifier)
                        .padding(start = 16.dp, end = if (endIcon != null || onClear != null && value.isNotEmpty() ||
                            onRestore != null && value.isEmpty()) 0.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 16.dp)) {
                        if (value.isEmpty() && placeholder != null) CtText(placeholder, CtTextStyleOf(textStyle), color = c.fg3)
                        inner()
                    }
                    if (unit != null) CtText(unit, type.data, color = c.fg3)
                    if (onClear != null && value.isNotEmpty()) {
                        CtIconButton(CockpitIcon.Close, stringResource(R.string.clear_named, label), onClear,
                            enabled = enabled, iconSize = 20.dp)
                    }
                    if (onRestore != null && value.isEmpty()) {
                        CtIconButton(CockpitIcon.Reset, stringResource(R.string.reset_named_default, label), onRestore,
                            enabled = enabled, iconSize = 20.dp, accent = enabled)
                    }
                    endIcon?.invoke()
                }
                attached?.invoke(anchorWidth)
                }
        }
        trailing?.invoke(this)
        }
        when {
            error != null -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CtIcon(CockpitIcon.Alert, null, size = 16.dp, tint = c.critical)
                CtText(error, type.caption, color = c.critical)
            }
            help != null -> CtText(help, type.caption, color = c.fg3)
        }
    }
}

/**
 * TV: the D-pad stops on the field box without opening the keyboard; OK starts editing
 * (input focus and keyboard). When editing ends without an arrow key (keyboard dismissed
 * with Back, focus cleared), focus returns to the box instead of falling back to the top
 * of the screen. [inputFocused] is the text field's own focus state.
 */
@Composable
private fun Modifier.remoteEditGate(enabled: Boolean, inputFocused: Boolean): Modifier {
    val box = remember { MutableInteractionSource() }
    val boxFocused by box.collectIsFocusedAsState()
    val boxFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    val leftByArrow = remember { booleanArrayOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val towardBox = if (androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl) Key.DirectionRight else Key.DirectionLeft
    androidx.compose.runtime.LaunchedEffect(inputFocused) {
        if (inputFocused || !editing) return@LaunchedEffect
        editing = false
        if (!leftByArrow[0]) boxFocus.requestFocus()
        leftByArrow[0] = false
    }
    return focusRequester(boxFocus)
        .onPreviewKeyEvent { event ->
            val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
            when {
                editing -> {
                    if (event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                        event.key == Key.DirectionLeft || event.key == Key.DirectionRight) leftByArrow[0] = true
                    false
                }
                // A button inside the box (clear, reset) has focus: arrows would bubble into the
                // text field, which takes them as caret moves, so move focus here instead. The
                // buttons end the row: towards the box steps back (Previous ends at the box), the
                // other way stays put rather than wrap around the screen.
                !boxFocused && event.key in RowArrows -> {
                    if (event.type == KeyEventType.KeyDown) when (event.key) {
                        Key.DirectionUp -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                        Key.DirectionDown -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                        towardBox -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Previous)
                    }
                    true
                }
                // Not when a button inside the box has focus: OK is theirs.
                !ok || !enabled || !boxFocused -> false
                event.type == KeyEventType.KeyUp -> {
                    editing = true
                    focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)
                    keyboard?.show()
                    true
                }
                else -> true
            }
        }
        .indication(box, ds.cooltool.cockpit.theme.rememberCtIndication(CockpitShapes.regular))
        .focusable(enabled, box)
        // Applies to the text field's own focus target inside: reachable only while editing.
        .focusProperties { canFocus = editing }
}

private val RowArrows = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

private fun CtTextStyleOf(style: TextStyle) = ds.cooltool.cockpit.theme.CtTextStyle(style)

/**
 * A text field with a menu of [presets] behind the chevron at its end. Typing edits the text
 * freely; choosing a preset replaces the whole text. The preset equal to the text is checked.
 */
@Composable
fun CtComboField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    presets: List<CtOption<String>>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    help: String? = null,
    error: String? = null,
    mono: Boolean = false,
    placeholder: String? = null,
    onRestore: (() -> Unit)? = null,
    maxMenuHeight: androidx.compose.ui.unit.Dp = 320.dp,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    var expanded by remember { mutableStateOf(false) }
    var above by remember { mutableStateOf(false) }
    val shape = attachedTriggerShape(expanded, above)
    val chevron by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, motion.medium(), label = "chevron")
    CtTextFieldFrame(value, label, modifier, enabled, help, error, mono, null, placeholder, null, null, onRestore,
        boxShape = shape,
        expanded = expanded,
        endIcon = {
            CtIconButton(CockpitIcon.Chevron, stringResource(R.string.choose_preset_for, label), { expanded = !expanded },
                Modifier.rotate(chevron), enabled = enabled, iconSize = 20.dp, accent = expanded)
        },
        attached = { width ->
            if (expanded) AttachedOptionsMenu(presets, presets.firstOrNull { it.value == value }?.value, width, maxMenuHeight,
                { above = it }, { expanded = false }) { expanded = false; onValueChange(it) }
        },
    ) { fieldModifier, style, interaction, decoration ->
        BasicTextField(value, onValueChange, fieldModifier, enabled = enabled, singleLine = true, textStyle = style,
            cursorBrush = SolidColor(c.accent), interactionSource = interaction, decorationBox = decoration)
    }
}
