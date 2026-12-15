package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class ReadingTemplateTest {
    @Test fun rendersLiteralTextAndEscapedBracesWithoutInterpretingTheValue() {
        assertEquals("CPU: 42%", ReadingTemplate.render("CPU: {value}", "42%"))
        assertEquals("{[Charging]}", ReadingTemplate.render("{{[{value}]}}", "Charging"))
        assertEquals("\$1 {value}", ReadingTemplate.render("{value}", "\$1 {value}"))
    }

    @Test fun anyCombinationIsValidAndUnknownBracesArePatterns() {
        listOf("", "constant", "{value}{value}", "{rounded}", "{value", "{value}}", "x".repeat(160)).forEach {
            assertTrue(it, ReadingTemplate.isValid(it))
        }
        listOf("{value}\n", "x".repeat(161)).forEach { assertFalse(it, ReadingTemplate.isValid(it)) }
        assertEquals("1 1", ReadingTemplate.render("{value} {value}", "1"))
        assertEquals("{value", ReadingTemplate.render("{value", "1"))
        assertEquals("{HH:mm}", ReadingTemplate.render("{HH:mm}", "1"))
        assertEquals(listOf(ReadingTemplate.Part.Pattern("HH:mm")), ReadingTemplate.parts("{HH:mm}"))
    }

    @Test fun problemsNameUnknownPlaceholdersIncludingFormerDatePatterns() {
        assertNull(ReadingTemplate.problem("{icon}{value}{units}{label}"))
        assertNotNull(ReadingTemplate.problem("{rounded}"))
        assertNotNull(ReadingTemplate.problem("{HH:mm}"))
    }

    @Test fun aSecondIconIsRejected() {
        assertFalse(ReadingTemplate.isValid("{icon}{value}{icon}"))
        assertEquals(ProblemKind.OneIcon, ReadingTemplate.problem("{icon}{icon}")?.kind)
        assertTrue(ReadingTemplate.isValid("{{icon}}{icon}"))
    }

    @Test fun secondsComeFromTheClockPattern() {
        assertTrue(ClockPatterns.showsSeconds("HH:mm:ss"))
        assertTrue(ClockPatterns.showsSeconds("HH:mm.SSS"))
        assertFalse(ClockPatterns.showsSeconds("EEE dd.MM HH:mm"))
        assertFalse(ClockPatterns.showsSeconds("HH:mm' s'"))
    }

    @Test fun clockPatternsValidate() {
        assertTrue(ClockPatterns.isValid("EEE dd.MM"))
        assertFalse(ClockPatterns.isValid("bbb"))
        assertFalse(ClockPatterns.isValid(""))
    }

    @Test fun templatesDoNotChangeSamplingDemand() {
        val original = PanelAppearance()
        val edited = original.copy(readingTemplates = mapOf(PanelMetric.Clock to "[{value}]"))
        assertEquals(original.requestedMetrics, edited.requestedMetrics)
        assertEquals(original.samplingIntervals(SamplingSettings()), edited.samplingIntervals(SamplingSettings()))
        assertThrows(IllegalArgumentException::class.java) {
            original.copy(readingTemplates = mapOf(PanelMetric.Clock to "a\nb"))
        }
    }

    @Test fun profileStorageAndPortableRecipesRetainTemplatesAndOldDocumentsDefaultEmpty() {
        val appearance = PanelAppearance(readingTemplates = mapOf(
            PanelMetric.BatteryLevel to "Battery [{value}]", PanelMetric.Clock to "{{{value}}}", PanelMetric.BatteryVoltage to "",
        ))
        val profile = PanelProfile("template", "Templates", content = ProfileContent(appearance = appearance))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertEquals(appearance, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
        val old = PanelProfile("old", "Old")
        assertTrue(ProfileCodec.decode(ProfileCodec.export(old)).content.appearance.readingTemplates.isEmpty())
    }
}
