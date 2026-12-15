package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtResetButton
import ds.cooltool.cockpit.component.CtTextField
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.metrics.*

@Composable
internal fun ReadingTemplateControls(
    draft: PanelAppearance, enabled: Boolean, metric: PanelMetric,
    change: (PanelAppearance) -> Unit,
) {
    val saved = draft.readingTemplates[metric]
    val default = draft.defaultTemplate(metric)
    var field by rememberSaveable(metric.storageKey, stateSaver = ReadingTemplateInputSaver) {
        mutableStateOf(ReadingTemplateInput.of(saved, default))
    }
    // Reads the latest draft, so fast typing never submits on top of a stale profile.
    val latest by rememberUpdatedState(draft)
    // The whole TextFieldValue, composition included: rebuilding it from text and selection drops
    // the keyboard's composing word, which loses letters and Backspaces while typing.
    var value by remember(metric.storageKey) { mutableStateOf(TextFieldValue(field.text, TextRange(field.text.length))) }
    // Typing (and placeholder buttons while the field has focus) stays local; leaving the field saves it.
    val texts = rememberTextCommit {
        field.submit(latest, metric, default)?.let { (submitted, appearance) ->
            field = submitted
            change(appearance)
        }
    }
    LaunchedEffect(saved, default, texts.editing) {
        if (texts.editing) return@LaunchedEffect
        field = field.synchronize(saved, default)
        if (value.text != field.text) value = TextFieldValue(field.text, TextRange(field.text.length))
    }
    val input = field.text
    fun edit(next: TextFieldValue) = texts.edit {
        field = field.edit(next.text)
        value = if (field.text == next.text) next
            else TextFieldValue(field.text, TextRange(next.selection.end.coerceAtMost(field.text.length)))
    }
    val selection = value.selection
    CtTextField(value, ::edit,
        stringResource(R.string.label_template), texts.field(), enabled = enabled, mono = true,
        keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions,
        error = ReadingTemplate.problem(input)?.text(),
        onClear = { edit(TextFieldValue("")) },
        onRestore = {
            field = ReadingTemplateInput.of(null, default)
            value = TextFieldValue(field.text, TextRange(field.text.length))
            if (saved != null) change(latest.copy(readingTemplates = latest.readingTemplates - metric))
        })
    // Insert a placeholder at the cursor (replacing a selection).
    val names = listOfNotNull("icon", "label", "value", "units".takeIf { draft.hasUnits(metric) })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        names.forEach { name ->
            CtButton(name, {
                val token = "{$name}"
                edit(TextFieldValue(input.replaceRange(selection.min, selection.max, token), TextRange(selection.min + token.length)))
            }, Modifier.weight(1f), style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill, enabled = enabled)
        }
    }
}

private val ReadingTemplateInputSaver = listSaver<ReadingTemplateInput, Any>(
    save = { listOf(it.text, it.observedTemplate != null, it.observedTemplate ?: "") },
    restore = { ReadingTemplateInput(it[0] as String, if (it[1] as Boolean) it[2] as String else null) },
)

/**
 * One field per value of a fixed-value text sensor. Custom text sensors shape their text with
 * extraction steps in their source section instead of rules here.
 */
@Composable
internal fun TextStateSection(
    draft: PanelAppearance, metric: PanelMetric, enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    val states = TextStates.of(metric) ?: return
    TextStateControls(draft, metric, states, enabled, change)
}

/**
 * One field per fixed value of a text sensor, prefilled with the value itself. An empty field
 * stays local and shows an error until filled; Reset inside an empty field restores the value.
 */
@Composable
private fun TextStateControls(
    draft: PanelAppearance, metric: PanelMetric, states: List<String>, enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    val saved = draft.textStates[metric].orEmpty()
    fun fieldsOf(names: Map<String, String>) = states.map { names[it] ?: it }
    var fields by remember(metric.storageKey) { mutableStateOf(fieldsOf(saved)) }
    var committed by remember(metric.storageKey) { mutableStateOf(saved) }
    val latest by rememberUpdatedState(draft)
    fun commit(next: List<String>) {
        if (next.any { TextStates.problem(it) != null }) return
        val names = states.zip(next).filter { (state, text) -> state != text }.toMap()
        committed = names
        if (names == latest.textStates[metric].orEmpty()) return
        change(latest.copy(textStates = if (names.isEmpty()) latest.textStates - metric else latest.textStates + (metric to names)))
    }
    // Typing stays local; leaving a field saves them.
    val texts = rememberTextCommit { commit(fields) }
    LaunchedEffect(saved, texts.editing) {
        if (!texts.editing && saved != committed) { fields = fieldsOf(saved); committed = saved }
    }
    states.forEachIndexed { index, state ->
        fun update(text: String) = texts.edit { fields = fields.toMutableList().also { it[index] = text.take(TextStates.MaxLength) } }
        CtTextField(fields[index], ::update, state, texts.field(), enabled = enabled, mono = true,
            keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions,
            error = TextStates.problem(fields[index])?.text(),
            onClear = { update("") }, onRestore = { update(state) })
    }
}
