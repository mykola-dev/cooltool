package ds.cooltool.custom

import ds.cooltool.metrics.*

/** The editable parts of a custom sensor's definition; checked per field before a live save. */
internal enum class CustomField { Title, Prefix, Location, Steps, Formula, Suffix, Decimals, Range, ErrorText, OnText, OffText }

/**
 * One extraction step as typed: a regex and what to output from its first match. The first step
 * reads the source; each later one the previous result, which it passes on when it does not match.
 */
internal data class StepFields(val pattern: String, val with: String = "\$0") {
    /** Problems with the regex and with the output, each shown under its own field. */
    fun errors(): Pair<Problem?, Problem?> {
        fun compiled(output: String?) =
            CompiledRecipe(CustomRecipe(pattern = pattern, replacement = output, valueKind = CustomValueKind.Text, decimals = 0))
        val patternError = if (pattern.length !in 1..512) ProblemKind.EnterCharacters(1, 512) else check { compiled(null) }
        val withError = when {
            with.isEmpty() -> ProblemKind.EnterOutput()
            with.length > 256 || with.any { it.isISOControl() } -> ProblemKind.UpToCharacters(256)
            patternError != null -> null
            else -> check { compiled(with) }
        }
        return patternError to withError
    }

    private inline fun check(block: () -> Unit): Problem? = try { block(); null }
        catch (error: IllegalArgumentException) { error.problem }
}

/**
 * Text-field state for one custom sensor. Regex flags live in the pattern as RE2 inline flags
 * (`(?i)`, `(?m)`, `(?s)`), so the stored booleans are always false after an edit. Pure; no IO.
 */
internal data class CustomFields(
    val id: PanelMetric,
    val title: String,
    val prefix: String,
    val kind: CustomSourceKind,
    val location: String,
    val steps: List<StepFields>,
    val text: Boolean,
    val formula: String,
    val suffix: String,
    val decimals: String,
    val minimum: String,
    val maximum: String,
    /** Hidden portable note from older recipes; preserved, not edited here. */
    val instructions: String = "",
    /** The preset the sensor was made from; kept so it can still be reset to it. */
    val preset: String? = null,
    /** What the panel shows when a read fails. */
    val errorText: String = DefaultErrorText,
    /** The built-in sensor a Derived source reads. */
    val source: PanelMetric = DefaultDerivedSource,
    /** An on/off value (Home Assistant only): a gauge that is empty or full and these two texts. */
    val onOff: Boolean = false,
    val onText: String = "ON",
    val offText: String = "OFF",
) {
    /** Field-specific problems. Empty means [build] succeeds. */
    fun errors(): Map<CustomField, Problem> {
        val result = mutableMapOf<CustomField, Problem>()
        if (title.isBlank() || title.length > 80 || title.any { it.isISOControl() }) result[CustomField.Title] = ProblemKind.EnterCharacters(1, 80)
        if (prefix.length !in 1..2 || prefix.any { it.isWhitespace() || it.isISOControl() })
            result[CustomField.Prefix] = ProblemKind.EnterShortLabel()
        if (kind == CustomSourceKind.Attribute && location.isNotEmpty() && !CustomPaths.allowed(location))
            result[CustomField.Location] = ProblemKind.NotAllowedAttribute()
        if (kind == CustomSourceKind.Process && location.isNotEmpty() && ShellCommand.parse(location) == null)
            result[CustomField.Location] = ProblemKind.CommandLimits(ShellCommand.MaxArguments, ShellCommand.MaxLength)
        if (kind == CustomSourceKind.Http) {
            // The address is never quoted: it may carry a password. Surrounding spaces are dropped when saved.
            if (location.isNotBlank()) HttpAddress.problem(location.trim())?.let { result[CustomField.Location] = it }
        }
        if (kind == CustomSourceKind.HomeAssistant && location.isNotEmpty() && HomeAssistantEntityRef.parse(location) == null)
            result[CustomField.Location] = ProblemKind.NotHomeAssistantEntity()
        if (errorText.length > MaxErrorText || errorText.any { it.isISOControl() }) result[CustomField.ErrorText] = ProblemKind.UpToCharacters(MaxErrorText)
        if (onOff) {
            fun problem(text: String) = if (text.length !in 1..MaxStateText || text.any { it.isISOControl() }) ProblemKind.EnterCharacters(1, MaxStateText) else null
            problem(onText)?.let { result[CustomField.OnText] = it }
            problem(offText)?.let { result[CustomField.OffText] = it }
        }
        // Each step shows its own errors; this entry only keeps an invalid step from being saved.
        if (steps.isEmpty() || steps.size > MaxRecipeSteps || steps.any { it.errors() != (null to null) })
            result[CustomField.Steps] = ProblemKind.FixStep()
        if (!text && !onOff) {
            check { CustomFormula.compile(formula) }?.let { result[CustomField.Formula] = it }
            if (suffix.length > 16 || suffix.any { it.isISOControl() }) result[CustomField.Suffix] = ProblemKind.UpToCharacters(16)
            if (decimals.toIntOrNull() !in 0..6) result[CustomField.Decimals] = ProblemKind.NumberRange(0, 6)
            check { range() }?.let { result[CustomField.Range] = it }
        }
        return result
    }

    fun recipe(): CustomRecipe {
        val first = steps.first()
        // The first step's default output stays implicit, so unedited presets compare equal.
        val implicit = CustomRecipe(pattern = first.pattern, valueKind = CustomValueKind.Text, decimals = 0).firstWith()
        return recipe(first.pattern, first.with.takeUnless { it == implicit })
    }

    private fun recipe(pattern: String, replacement: String?) = CustomRecipe(
        kind, instructions, pattern, replacement,
        steps = steps.drop(1).map { RecipeStep(it.pattern, it.with) },
        valueKind = if (text) CustomValueKind.Text else CustomValueKind.Number,
        formula = if (text || onOff) "" else formula, suffix = if (text || onOff) "" else suffix,
        decimals = if (text || onOff) 0 else decimals.toIntOrNull() ?: -1,
        errorText = errorText,
        source = source.takeIf { kind == CustomSourceKind.Derived },
        onText = onText.takeIf { onOff }, offText = offText.takeIf { onOff },
    )

    /** Null when neither end is set; both are required otherwise. */
    fun range(): PlotRange? {
        // An on/off gauge is empty at off and full at on.
        if (onOff) return PlotRange(0.0, 1.0)
        if (text || minimum.isBlank() && maximum.isBlank()) return null
        val low = minimum.trim().toDoubleOrNull()
        val high = maximum.trim().toDoubleOrNull()
        need(low != null && high != null) { ProblemKind.EnterBothNumbers() }
        need(low < high) { ProblemKind.MinimumBelowMaximum() }
        return PlotRange(low, high)
    }

    /** Throws [IllegalArgumentException] when [errors] is not empty. */
    fun build(): Pair<CustomSensor, PlotRange?> {
        val recipe = recipe()
        CompiledRecipe(recipe)
        // A command line is stored normalized: one space between the program and each argument.
        val bound = when (kind) {
            CustomSourceKind.Process -> ShellCommand.parse(location)?.line.orEmpty()
            CustomSourceKind.Http -> location.trim()
            else -> location
        }
        val binding = bound.takeIf { it.isNotEmpty() && kind != CustomSourceKind.Derived }?.let { CustomBinding(kind, it) }
        val sensor = CustomSensor(id, title.trim(), prefix, if (text) MetricUnit.Text else MetricUnit.Scalar, recipe, binding, preset)
        return sensor to range()
    }

    /**
     * [ref] of [entity] chosen in the Home Assistant chooser: the source and how the value reads
     * (number with its unit and scale, text or on/off) start from what the server says. The entity's
     * name (and the short label from it) fills only an empty name; a name the user gave is kept.
     * [stateWord] writes a suggested on/off text in the app's language.
     */
    fun withHomeAssistant(ref: HomeAssistantEntityRef, entity: HomeAssistantEntity,
                          stateWord: (String) -> String = { it }): CustomFields {
        val suggestion = entity.suggest(ref.attribute)
        val range = if (suggestion.kind == HomeAssistantValueKind.Number) suggestion.range ?: DefaultCustomPlotRange else null
        val named = !isDefaultTitle(title)
        return copy(
            kind = CustomSourceKind.HomeAssistant, location = ref.location, steps = HomeAssistantSteps,
            title = if (named) title else suggestion.title, prefix = if (named) prefix else prefixFor(suggestion.title),
            text = suggestion.kind == HomeAssistantValueKind.Text, onOff = suggestion.kind == HomeAssistantValueKind.OnOff,
            onText = suggestion.onText?.let(stateWord) ?: onText, offText = suggestion.offText?.let(stateWord) ?: offText,
            formula = "", suffix = suggestion.suffix, decimals = suggestion.decimals.toString(),
            minimum = range?.minimum?.let(::plain).orEmpty(), maximum = range?.maximum?.let(::plain).orEmpty(),
        )
    }

    companion object {
        fun from(sensor: CustomSensor, range: PlotRange?): CustomFields {
            val recipe = sensor.recipe ?: CustomRecipe(pattern = "(.+)")
            return CustomFields(
                sensor.id, sensor.title, sensor.shortLabel, recipe.sourceKind, sensor.binding?.location.orEmpty(),
                listOf(StepFields(recipe.pattern, recipe.firstWith())) + recipe.steps.map { StepFields(it.pattern, it.with) },
                sensor.unit == MetricUnit.Text,
                recipe.formula, recipe.suffix, recipe.decimals.toString(),
                range?.minimum?.let(::plain).orEmpty(), range?.maximum?.let(::plain).orEmpty(), recipe.instructions,
                sensor.preset, recipe.errorText, recipe.source ?: DefaultDerivedSource,
                recipe.binary, recipe.onText ?: "ON", recipe.offText ?: "OFF",
            )
        }

        /** The pattern of a Home Assistant source: the whole state or attribute text, no extraction to edit. */
        val HomeAssistantSteps = listOf(StepFields("(.+)", "\$1"))

        /**
         * The short label (default gauge caption) a name gives: its first two letters or digits. It is
         * taken once, when an empty name is first filled; later renames keep the short label.
         */
        fun prefixFor(title: String) = title.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "X" }

        /** The generated name of an unnamed sensor ([DefaultCustomTitle]); the Name field shows it as its hint. */
        fun isDefaultTitle(title: String) = DefaultCustomTitle.number(title) != null

        fun defaultTitle(taken: Collection<String>): String = DefaultCustomTitle.next(taken)

        /**
         * [next] as saved after editing [saved]: a name filled in for the first time (the saved one
         * was the generated default) also gives the short label; any other rename keeps it.
         */
        fun named(saved: String, next: CustomFields): CustomFields =
            if (isDefaultTitle(saved) && !isDefaultTitle(next.title)) next.copy(prefix = prefixFor(next.title)) else next

        /** A new, unbound numeric sensor that reads nothing until a source is chosen. */
        fun blank(title: String) = CustomSensor(
            PanelMetric.newCustom(), title, "X", MetricUnit.Scalar, CustomRecipe(pattern = "(.+)"),
        )

        private fun plain(value: Double) = if (value == Math.floor(value) && kotlin.math.abs(value) < 1e15)
            value.toLong().toString() else value.toString()

        private inline fun check(block: () -> Unit): Problem? = try { block(); null }
            catch (error: IllegalArgumentException) { error.problem }
    }
}

/** The source a new Derived sensor starts from. */
internal val DefaultDerivedSource = PanelMetric.BatteryLevel
