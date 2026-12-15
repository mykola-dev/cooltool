package ds.cooltool.metrics

/**
 * Label template: literal text, any number of `{value}`, `{units}` and `{label}` (the short text
 * prefix) and at most one `{icon}`. Other `{…}` are kept as typed. Doubled braces escape literal
 * braces; a brace without a partner is literal. An empty template is valid. Whitespace next to
 * `{icon}` is not drawn: the panel's icon spacing separates the icon from its text.
 */
object ReadingTemplate {
    const val MaxLength = 160
    const val Default = "{icon}{value}{units}"
    /** For sensors without units (text, satellites, date/time). */
    const val DefaultWithoutUnits = "{icon}{value}"
    private const val MaxPatternLength = 40

    sealed interface Part {
        data class Text(val text: String) : Part
        data object Value : Part
        data object Units : Part
        data object Icon : Part
        data object Label : Part
        /** `{…}` that is not a placeholder; [pattern] excludes the braces. */
        data class Pattern(val pattern: String) : Part
    }

    private val placeholders = mapOf(
        "value" to Part.Value, "units" to Part.Units, "icon" to Part.Icon, "label" to Part.Label,
    )

    fun isValid(template: String): Boolean = withinLimits(template) && parse(template).count { it == Part.Icon } <= 1

    private fun withinLimits(template: String) = template.length <= MaxLength && template.none { it.isISOControl() }

    /** Text rendering; the icon is omitted (it is drawn, not typed) and patterns stay as typed. */
    fun render(template: String, value: String, units: String = "", label: String = ""): String =
        parts(template).joinToString("") {
            when (it) {
                is Part.Text -> it.text
                Part.Value -> value
                Part.Units -> units
                Part.Label -> label
                Part.Icon -> ""
                is Part.Pattern -> "{${it.pattern}}"
            }
        }

    fun parts(template: String): List<Part> {
        require(isValid(template))
        return parse(template)
    }

    private fun parse(template: String): List<Part> {
        val result = mutableListOf<Part>()
        val text = StringBuilder()
        fun flush() { if (text.isNotEmpty()) { result += Part.Text(text.toString()); text.clear() } }
        var index = 0
        while (index < template.length) {
            when {
                template.startsWith("{{", index) -> { text.append('{'); index += 2 }
                template.startsWith("}}", index) -> { text.append('}'); index += 2 }
                template[index] == '{' -> {
                    val close = template.indexOf('}', index + 1)
                    val name = if (close < 0) null else template.substring(index + 1, close)
                    if (name == null || name.isEmpty() || '{' in name || name.length > MaxPatternLength) {
                        text.append('{'); index++
                    } else {
                        flush()
                        result += placeholders[name] ?: Part.Pattern(name)
                        index = close + 1
                    }
                }
                else -> text.append(template[index++])
            }
        }
        flush()
        return result
    }

    /** The first problem the editor should show, or null. */
    fun problem(template: String): Problem? {
        if (!withinLimits(template)) return ProblemKind.TemplateLimits(MaxLength)
        if (!isValid(template)) return ProblemKind.OneIcon()
        parts(template).filterIsInstance<Part.Pattern>().firstOrNull()?.let { part ->
            return ProblemKind.UnknownPlaceholder(part.pattern)
        }
        return null
    }

    /** [parts] written back as a template: braces in text doubled, placeholders and patterns in braces. */
    fun write(parts: List<Part>): String = parts.joinToString("") {
        when (it) {
            is Part.Text -> it.text.replace("{", "{{").replace("}", "}}")
            Part.Value -> "{value}"
            Part.Units -> "{units}"
            Part.Icon -> "{icon}"
            Part.Label -> "{label}"
            is Part.Pattern -> "{${it.pattern}}"
        }
    }
}
