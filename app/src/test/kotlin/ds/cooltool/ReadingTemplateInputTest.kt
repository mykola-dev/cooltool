package ds.cooltool

import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class ReadingTemplateInputTest {
    private val metric = PanelMetric.BatteryLevel
    private val default = ReadingTemplate.Default

    @Test fun openingAutomaticTemplateDoesNotCreateAnOverride() {
        val field = ReadingTemplateInput.of(null, default)
        assertEquals(default, field.text)
        assertNull(field.observedTemplate)
        assertEquals(field, field.synchronize(null, default))
        assertNull(field.submit(PanelAppearance(), metric, default))
    }

    @Test fun everyTemplateIncludingEmptyIsSubmittedAtOnce() {
        listOf("", "{value} {value}", "{other}", "Battery: {valu").forEach { text ->
            val (_, changed) = ReadingTemplateInput.of(null, default).edit(text).submit(PanelAppearance(), metric, default)!!
            assertEquals(text, changed.readingTemplates[metric])
        }
    }

    @Test fun lateEchoesOfOwnSubmissionsNeverUndoNewerTyping() {
        // Typing "ab", then Backspace to "a"; the profile echoes "ab" after the field shows "a".
        var field = ReadingTemplateInput.of(null, default)
        var draft = PanelAppearance()
        for (text in listOf("ab", "a")) {
            field = field.edit(text)
            val (next, changed) = field.submit(draft, metric, default)!!
            field = next; draft = changed
        }
        field = field.synchronize("ab", default)
        assertEquals("a", field.text)
        field = field.synchronize("a", default)
        assertEquals("a", field.text)
    }

    @Test fun outsideChangesReplaceTheText() {
        val field = ReadingTemplateInput.of("Old: {value}", default)
        assertEquals("New: {value}", field.synchronize("New: {value}", default).text)
        val automatic = field.synchronize(null, default)
        assertEquals(default, automatic.text)
        assertNull(automatic.observedTemplate)
    }

    @Test fun lineBreaksAreDroppedAndLengthIsBounded() {
        val field = ReadingTemplateInput.of(null, default)
        assertEquals("ab", field.edit("a\nb").text)
        assertEquals(ReadingTemplate.MaxLength, field.edit("x".repeat(200)).text.length)
        assertTrue(field.edit("x".repeat(200)).valid)
    }
}
