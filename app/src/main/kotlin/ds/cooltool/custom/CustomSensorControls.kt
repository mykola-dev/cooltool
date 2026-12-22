package ds.cooltool.custom

import ds.cooltool.cockpit.effect.well
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.*
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.designsystem.SettingsSectionDivider
import ds.cooltool.designsystem.SettingsSectionHeader
import ds.cooltool.engine.AppearanceEditState
import ds.cooltool.engine.AppearanceEditor
import ds.cooltool.engine.AppearanceError
import ds.cooltool.R
import ds.cooltool.text
import ds.cooltool.metrics.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull

/**
 * The custom-only part of a sensor page: identity, source, extraction and value. Every valid
 * edit is live-saved like any other sensor setting (no Apply/Test/Cancel); an invalid field shows
 * its error and keeps the last valid definition running. A read-only source preview follows edits.
 */
@Composable
internal fun CustomSensorControls(
    metric: PanelMetric, state: AppearanceEditState, editor: AppearanceEditor, enabled: Boolean,
    selectDocument: () -> Unit, preview: suspend (CustomSensor) -> CustomPreview,
    retainedFields: MutableState<CustomFields>? = null,
) {
    val draft = state.draft ?: return
    val sensor = draft.registry.customSensor(metric) ?: return
    val editable = enabled && state.error != AppearanceError.Conflict && (!state.saving || editor.liveSave)
    val session = LocalCustomEdits.current
    // Reset in the top bar bumps the counter, so even unsaved invalid fields reload from the preset.
    val fieldsState: MutableState<CustomFields> = retainedFields ?:
        remember(metric, session.resets) { mutableStateOf(CustomFields.from(sensor, draft.ranges[metric])) }
    var fields by fieldsState
    // While the URL field has focus the edit stays local: nothing is saved, so no half-typed address is requested.
    var urlFocused by remember(metric) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // A document chosen in the system picker arrives through the draft, not through a field.
    LaunchedEffect(sensor.binding) {
        val bound = sensor.binding
        if (bound?.kind == CustomSourceKind.Document && fields.location != bound.location) {
            fields = fields.copy(kind = CustomSourceKind.Document, location = bound.location)
        }
    }
    val errors = fields.errors()
    // An invalid field keeps the edit local; the top bar still offers Reset for it.
    val unsaved = errors.isNotEmpty()
    LaunchedEffect(metric, unsaved) { session.pending = if (unsaved) metric else session.pending.takeUnless { it == metric } }
    DisposableEffect(metric) { onDispose { if (retainedFields == null && session.pending == metric) session.pending = null } }
    fun update(input: CustomFields) {
        val current = editor.state.value.draft
        val saved = current?.registry?.customSensors?.firstOrNull { it.id == metric }
        // The name and short label are edited in Appearance; a field here that did not change them
        // (only a Home Assistant entity names an unnamed sensor) keeps the saved ones, never a stale copy.
        val own = if (saved != null && input.title == fields.title && input.prefix == fields.prefix)
            input.copy(title = saved.title, prefix = saved.shortLabel) else input
        // A name filled in for the first time also gives the short label; later renames keep it.
        val next = saved?.let { CustomFields.named(it.title, own) } ?: own
        fields = next
        if (next.errors().isNotEmpty()) return
        if (current == null || metric !in current.registry) return
        val (definition, range) = try { next.build() } catch (_: IllegalArgumentException) { return }
        val changed = current.withCustomDefinition(definition, range)
        if (changed != current) editor.change(changed)
    }
    val texts = ds.cooltool.rememberTextCommit { update(fields) }
    // A change made elsewhere (Reset to the preset) replaces the fields; our own saved edits match already.
    val range = draft.ranges[metric]
    LaunchedEffect(sensor, range) {
        if (urlFocused || texts.editing) return@LaunchedEffect
        val own = if (fields.errors().isEmpty()) runCatching { fields.build() }.getOrNull() else null
        if (own != null && own != (sensor to range)) fields = CustomFields.from(sensor, range)
    }
    // Leaving the page with the URL still focused saves what was typed.
    DisposableEffect(metric) { onDispose { if (urlFocused) update(fields) } }
    fun setUrl(text: String) {
        val next = fields.copy(location = text)
        if (urlFocused) fields = next else update(next)
    }

    // Typing stays local; leaving the field (another field, Done, hiding the keyboard, the screen) saves it.
    @Composable
    fun field(label: String, value: String, key: CustomField, max: Int, mono: Boolean = true,
              help: String? = null, placeholder: String? = null, modifier: Modifier = Modifier,
              default: String? = null, change: (String) -> CustomFields) =
        CtTextField(value, { if (it.length <= max) texts.edit { fields = change(it) } }, label, modifier.then(texts.field()),
            enabled = editable, help = help, error = errors[key]?.text(), mono = mono, placeholder = placeholder,
            keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions,
            onRestore = default?.let { d -> { texts.edit { fields = change(d) } } })

    SettingsSectionHeader(stringResource(R.string.custom_source))
    CtDropdown(stringResource(R.string.chart_source_label), fields.kind,
        listOf(CtOption(CustomSourceKind.Attribute, stringResource(R.string.source_file), CockpitIcon.Code),
            CtOption(CustomSourceKind.Document, stringResource(R.string.source_document), CockpitIcon.Log),
            CtOption(CustomSourceKind.Process, stringResource(R.string.source_process), CockpitIcon.Cpu,
                badge = stringResource(R.string.title_shell_link)),
            CtOption(CustomSourceKind.Http, "HTTP", CockpitIcon.Cloud),
            CtOption(CustomSourceKind.Derived, stringResource(R.string.source_derived), CockpitIcon.Derived),
            CtOption(CustomSourceKind.HomeAssistant, "Home Assistant", CockpitIcon.Home)),
        { kind ->
            if (kind != fields.kind) update(fields.copy(kind = kind,
                location = if (kind == CustomSourceKind.Process) ShellProgram.Top.line() else "",
                // A Home Assistant value needs no extraction; other sources start without on/off.
                steps = if (kind == CustomSourceKind.HomeAssistant) CustomFields.HomeAssistantSteps else fields.steps,
                onOff = fields.onOff && kind == CustomSourceKind.HomeAssistant))
        },
        enabled = editable,
    )
    if (fields.kind == CustomSourceKind.HomeAssistant) {
        ds.cooltool.homeassistant.HomeAssistantSourceBox(fields.location, editable, metric)
    } else if (fields.kind == CustomSourceKind.Derived) {
        // Any built-in sensor; its reading reaches Extraction as plain text.
        val words = ds.cooltool.panel.readingWords()
        val order = ds.cooltool.LocalSensorOrder.current
        val sources = remember(words, order) {
            MetricCatalog.descriptors.filter { it.listed }.map { it.metric }.arrangedBy(order)
                .map { CtOption(it, words.title(it, SensorRegistry.BuiltIn)) }
        }
        CtDropdown(stringResource(R.string.source_sensor), fields.source, sources,
            { next -> if (next != fields.source) update(fields.copy(source = next)) }, enabled = editable)
    } else if (fields.kind == CustomSourceKind.Attribute) {
        field(stringResource(R.string.source_path), fields.location, CustomField.Location, 1024, placeholder = "/proc/meminfo") { fields.copy(location = it) }
    } else if (fields.kind == CustomSourceKind.Process) {
        // The program comes from a fixed list; the arguments are the user's own, passed without a shell.
        val program = ShellProgram.of(fields.location.substringBefore(' '))
        CtDropdown(stringResource(R.string.source_program), program, ShellProgram.entries.map { CtOption<ShellProgram?>(it, it.title) },
            { next -> if (next != null && next != program) update(fields.copy(location = next.line())) }, enabled = editable)
        if (program != null) {
            field(stringResource(R.string.source_arguments), fields.location.substringAfter(' ', ""), CustomField.Location, ShellCommand.MaxLength,
                default = program.defaultArguments.takeIf { it.isNotEmpty() }) { fields.copy(location = program.command + " " + it) }
        }
    } else if (fields.kind == CustomSourceKind.Http) {
        // A plain GET. user:password@ in the address is sent as Basic authentication, never in the request line.
        // Typing stays local while the field has focus; focus loss or IME Done saves it.
        CtTextField(fields.location, { if (it.length <= HttpAddress.MaxLength) setUrl(it) }, stringResource(R.string.source_url),
            Modifier.onFocusChanged { focus ->
                val had = urlFocused
                urlFocused = focus.hasFocus
                if (had && !focus.hasFocus) update(fields)
            }.then(texts.field()),
            enabled = editable, help = stringResource(R.string.source_url_help).takeIf { urlFocused }, error = errors[CustomField.Location]?.text(),
            mono = true, placeholder = "https://…",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { update(fields); focusManager.clearFocus() }),
            onClear = { setUrl("") })
    } else {
        CtStateBox(CockpitIcon.Log, if (fields.location.isEmpty()) stringResource(R.string.document_none) else stringResource(R.string.document_selected),
            subtitle = fields.location.ifEmpty { stringResource(R.string.document_rules) },
            tone = if (fields.location.isEmpty()) CtStateTone.Stale else CtStateTone.Normal) {
            CtIconButton(CockpitIcon.Edit, stringResource(R.string.document_select), selectDocument, enabled = editable)
            CtIconButton(CockpitIcon.Close, stringResource(R.string.document_unbind), { update(fields.copy(location = "")) },
                enabled = editable && fields.location.isNotEmpty())
        }
    }
    SettingsSectionDivider()

    // Home Assistant states and attributes arrive as the value itself: nothing to extract.
    if (fields.kind != CustomSourceKind.HomeAssistant) {
        SettingsSectionHeader(stringResource(R.string.extraction))
        // Maintainer-requested note on how the steps work, once under the section title.
        CtHelp(stringResource(R.string.extraction_help))
        ExtractionSteps(fields.steps, editable, texts,
            type = { steps -> texts.edit { fields = fields.copy(steps = steps) } }) { update(fields.copy(steps = it)) }
        SettingsSectionDivider()
    }

    SettingsSectionHeader(stringResource(R.string.value))
    val valueKind = when {
        fields.onOff -> HomeAssistantValueKind.OnOff
        fields.text -> HomeAssistantValueKind.Text
        else -> HomeAssistantValueKind.Number
    }
    // Number and Text show different sensor sections above this one; the value type stays under the finger.
    val scroll = LocalSettingsScroll.current
    var valueTypeY by remember(metric) { mutableStateOf<Float?>(null) }
    var anchorY by remember(metric) { mutableStateOf<Float?>(null) }
    LaunchedEffect(anchorY) { if (anchorY != null) { delay(800); anchorY = null } }
    CtSegmented(listOfNotNull(CtSegment(HomeAssistantValueKind.Number, stringResource(R.string.value_number), CockpitIcon.Gauge),
        CtSegment(HomeAssistantValueKind.Text, stringResource(R.string.value_text), CockpitIcon.Label),
        // On/off values come from Home Assistant's binary sensors, switches and true/false attributes.
        CtSegment(HomeAssistantValueKind.OnOff, stringResource(R.string.value_on_off), CockpitIcon.Power).takeIf { fields.kind == CustomSourceKind.HomeAssistant }),
        valueKind, { kind ->
            if (kind != valueKind) {
                anchorY = valueTypeY
                val numeric = kind == HomeAssistantValueKind.Number
                update(fields.copy(text = kind == HomeAssistantValueKind.Text, onOff = kind == HomeAssistantValueKind.OnOff,
                    minimum = if (numeric && fields.minimum.isBlank() && fields.maximum.isBlank()) "0" else fields.minimum,
                    maximum = if (numeric && fields.minimum.isBlank() && fields.maximum.isBlank()) "100" else fields.maximum))
            }
        }, stringResource(R.string.value_type),
        Modifier.onGloballyPositioned { coordinates ->
            val y = coordinates.positionInWindow().y
            valueTypeY = y
            val anchor = anchorY
            if (anchor != null && scroll != null && kotlin.math.abs(y - anchor) > .5f) scroll.dispatchRawDelta(y - anchor)
        },
        fill = true, enabled = editable)
    if (fields.onOff) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            field(stringResource(R.string.value_on), fields.onText, CustomField.OnText, MaxStateText, mono = false, modifier = Modifier.weight(1f),
                default = stringResource(R.string.seed_state_on)) { fields.copy(onText = it) }
            field(stringResource(R.string.value_off_field), fields.offText, CustomField.OffText, MaxStateText, mono = false, modifier = Modifier.weight(1f),
                default = stringResource(R.string.seed_state_off)) { fields.copy(offText = it) }
        }
    } else if (!fields.text) {
        field(stringResource(R.string.formula), fields.formula, CustomField.Formula, 256, placeholder = "x",
            help = stringResource(R.string.formula_help)) { fields.copy(formula = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            field(stringResource(R.string.unit), fields.suffix, CustomField.Suffix, 16, modifier = Modifier.weight(1f)) { fields.copy(suffix = it) }
            field(stringResource(R.string.decimals), fields.decimals, CustomField.Decimals, 1, modifier = Modifier.weight(1f), default = "0") { fields.copy(decimals = it) }
        }
        CtDescribed(stringResource(R.string.range_help)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                field(stringResource(R.string.minimum), fields.minimum, CustomField.Range, 32, modifier = Modifier.weight(1f)) { fields.copy(minimum = it) }
                field(stringResource(R.string.maximum), fields.maximum, CustomField.Range, 32, modifier = Modifier.weight(1f)) { fields.copy(maximum = it) }
            }
        }
    }
    field(stringResource(R.string.on_error), fields.errorText, CustomField.ErrorText, MaxErrorText, mono = false, default = DefaultErrorText) {
        fields.copy(errorText = it)
    }
    SettingsSectionDivider()

    SourcePreview(sensor, preview)
}

/**
 * The extraction chain: per step a full-width Regex and With, then add (left) and delete (right)
 * under With. A new step is inserted right after the one whose + was pressed.
 */
/**
 * A custom sensor's Name, the first field of its Appearance. An unnamed sensor keeps its generated
 * "Custom sensor N" as the hint of an empty field; emptying the field returns to it. Typing stays
 * local and is saved when the field is left.
 */
@Composable
internal fun CustomNameField(metric: PanelMetric, state: AppearanceEditState, editor: AppearanceEditor, enabled: Boolean) {
    val draft = state.draft ?: return
    val sensor = draft.registry.customSensor(metric) ?: return
    val editable = enabled && state.error != AppearanceError.Conflict && (!state.saving || editor.liveSave)
    val unnamed = remember(metric, sensor.title) {
        if (CustomFields.isDefaultTitle(sensor.title)) sensor.title
        else CustomFields.defaultTitle(draft.registry.customSensors.filter { it.id != metric }.map { it.title })
    }
    fun shown(title: String) = title.takeUnless { CustomFields.isDefaultTitle(it) }.orEmpty()
    var text by remember(metric) { mutableStateOf(shown(sensor.title)) }
    val texts = ds.cooltool.rememberTextCommit {
        val current = editor.state.value.draft ?: return@rememberTextCommit
        val saved = current.registry.customSensor(metric) ?: return@rememberTextCommit
        val title = text.trim().ifEmpty { unnamed }
        if (title == saved.title || title.any { it.isISOControl() }) return@rememberTextCommit
        // A name filled in for the first time also gives the short label; later renames keep it.
        val prefix = if (CustomFields.isDefaultTitle(saved.title) && !CustomFields.isDefaultTitle(title))
            CustomFields.prefixFor(title) else saved.shortLabel
        val changed = current.withCustomDefinition(saved.copy(title = title, shortLabel = prefix), current.ranges[metric])
        if (changed != current) editor.change(changed)
    }
    // A change made elsewhere (Reset, a Home Assistant entity) shows unless the field is being edited.
    LaunchedEffect(sensor.title) { if (!texts.editing) text = shown(sensor.title) }
    CtTextField(text, { if (it.length <= 80) texts.edit { text = it } }, stringResource(R.string.name), Modifier.then(texts.field()),
        enabled = editable, placeholder = ds.cooltool.panel.readingWords().customTitle(unnamed),
        keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions)
}

@Composable
private fun ExtractionSteps(
    steps: List<StepFields>, editable: Boolean, texts: ds.cooltool.TextCommit,
    type: (List<StepFields>) -> Unit, change: (List<StepFields>) -> Unit,
) {
    steps.forEachIndexed { index, step ->
        if (index > 0) CtDivider(style = CtDividerStyle.Plain)
        val (patternError, withError) = step.errors()
        val number = index + 1
        fun set(next: StepFields) = type(steps.toMutableList().also { it[index] = next })
        CtTextField(step.pattern, { if (it.length <= 512) set(step.copy(pattern = it)) },
            if (steps.size == 1) stringResource(R.string.regex) else stringResource(R.string.regex_step, number), texts.field(), enabled = editable, error = patternError?.text(),
            mono = true, keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions)
        CtTextField(step.with, { if (it.length <= 256) set(step.copy(with = it)) },
            if (steps.size == 1) stringResource(R.string.with) else stringResource(R.string.with_step, number), texts.field(), enabled = editable, error = withError?.text(),
            mono = true, keyboardOptions = texts.keyboardOptions, keyboardActions = texts.keyboardActions,
            onRestore = { set(step.copy(with = "\$0")) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (steps.size < MaxRecipeSteps) {
                CtIconButton(CockpitIcon.Add, stringResource(R.string.step_add_after, number),
                    { change(steps.toMutableList().also { it.add(index + 1, StepFields("")) }) }, enabled = editable, accent = true)
            } else Spacer(Modifier)
            if (steps.size > 1) {
                CtIconButton(CockpitIcon.Trash, stringResource(R.string.step_delete, number),
                    { change(steps.toMutableList().also { it.removeAt(index) }) }, enabled = editable)
            }
        }
    }
}

/** Re-reads the saved definition once after each change settles; never cancels a read in flight. */
@Composable
private fun SourcePreview(sensor: CustomSensor, preview: suspend (CustomSensor) -> CustomPreview) {
    SettingsSectionHeader(stringResource(R.string.source_preview))
    if (sensor.binding == null && sensor.derivedSource == null) {
        CtStateBox(CockpitIcon.Info, stringResource(R.string.no_source), subtitle = stringResource(R.string.no_source_help),
            tone = CtStateTone.Stale)
        return
    }
    var result by remember(sensor.id) { mutableStateOf<CustomPreview?>(null) }
    var requested by remember(sensor.id) { mutableStateOf<CustomSensor?>(null) }
    val identity = sensor.readIdentity()
    val shown = LocalSettingsPageShown.current
    LaunchedEffect(identity, shown) {
        if (!shown) return@LaunchedEffect
        delay(400)
        requested = sensor
    }
    LaunchedEffect(sensor.id) {
        snapshotFlow { requested }.filterNotNull().conflate().collect { result = preview(it) }
    }
    val current = result
    if (current == null) {
        CtStateBox(CockpitIcon.Time, stringResource(R.string.reading_source), tone = CtStateTone.Stale)
        return
    }
    val sample = current.sample
    val (icon, tone) = when (sample.state) {
        SampleState.Ready -> CockpitIcon.Check to CtStateTone.Normal
        SampleState.Stale, SampleState.Waiting -> CockpitIcon.Time to CtStateTone.Stale
        SampleState.Unavailable, SampleState.PermissionRequired -> CockpitIcon.Alert to CtStateTone.Down
    }
    // A successful read speaks for itself through the contents below; only problems get a box.
    if (sample.state != SampleState.Ready) CtStateBox(icon, stringResource(R.string.value_unavailable), subtitle = sample.problem?.text() ?: sample.reason, tone = tone)
    if (current.details.isNotEmpty()) {
        val c = Cockpit.colors
        val shape = Cockpit.shapes.regular
        Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).well(shape, ring = c.line)
            .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            CtText(current.details.replace("\\n", "\\n\n"), Cockpit.type.data, color = c.fg2)
        }
    }
}
