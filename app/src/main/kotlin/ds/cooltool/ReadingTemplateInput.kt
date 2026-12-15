package ds.cooltool

import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.ReadingTemplate

/**
 * The template being typed. Every keystroke is submitted at once; echoes of values this field
 * submitted itself (which can arrive late, after newer keystrokes) never replace the text. Only
 * an outside change, such as Reset or a profile switch, does.
 */
internal data class ReadingTemplateInput(
    val text: String,
    val observedTemplate: String?,
    private val submitted: List<String> = emptyList(),
) {
    companion object {
        /** The field for a stored [template] (null: the sensor's [default]). */
        fun of(template: String?, default: String) = ReadingTemplateInput(template ?: default, template)
    }

    val valid get() = ReadingTemplate.isValid(text)

    fun edit(value: String) = copy(text = value.filterNot { it.isISOControl() }.take(ReadingTemplate.MaxLength))

    fun synchronize(template: String?, default: String) = when (template) {
        observedTemplate -> this
        in submitted -> copy(observedTemplate = template)
        else -> copy(text = template ?: default, observedTemplate = template, submitted = emptyList())
    }

    /** The field after submitting [text] and the profile change, or null when nothing changes. */
    fun submit(draft: PanelAppearance, metric: PanelMetric, default: String): Pair<ReadingTemplateInput, PanelAppearance>? {
        if (!valid || (draft.readingTemplates[metric] ?: default) == text) return null
        return copy(submitted = (submitted + text).takeLast(16)) to
            draft.copy(readingTemplates = draft.readingTemplates + (metric to text))
    }
}
