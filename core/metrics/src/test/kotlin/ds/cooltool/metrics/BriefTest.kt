package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class BriefTest {
    private fun failure(recipe: CustomRecipe, text: String): RecipeFailure =
        assertThrows(RecipeFailure::class.java) { CompiledRecipe(recipe).evaluate(text.toByteArray()) }

    @Test fun everyBriefIsOneOrTwoWordsThatCanFitTheSensorsList() {
        val values = Brief::class.java.declaredFields.filter { it.type == String::class.java }.map { it.get(null) as String }
        assertTrue(values.size > 20)
        values.forEach { assertTrue(it, it.split(' ').size <= 3 && it.length <= 16 && it.isNotBlank()) }
        assertEquals("HTTP 404", Brief.http(404))
    }

    @Test fun samplesCarryTheBriefTheyWereCreatedWith() {
        val failed = MetricSample.unavailable("Pattern did not match.", Brief.NoMatch)
        assertEquals("No match", failed.brief)
        assertEquals("Pattern did not match.", failed.reason)
        assertEquals(Brief.Permission, MetricSample.permission("Denied by Android").brief)
        assertEquals(Brief.NeedsShellLink, shellLinkRequired().brief)
        assertEquals(Brief.BadNumber, MetricSample.number(Double.NaN, 0).brief)
        assertNull(MetricSample.number(1.0, 0).brief)
        assertNull(MetricSample.waiting("Starting").brief)
    }

    @Test fun recipeFailuresNameTheirBriefWhereTheyAreRaised() {
        val number = CustomRecipe(pattern = "([0-9.]+)")
        assertEquals(Brief.NoMatch, failure(number, "no digits here").brief)
        assertEquals(Brief.BadNumber, failure(number.copy(pattern = "(x[a-z]+)"), "xyz").brief)
        assertEquals(Brief.BadNumber, failure(number.copy(formula = "x/0"), "5").brief)
        assertEquals(Brief.NoMatch, failure(number.copy(pattern = "([0-9]*)"), "abc").brief)
        val text = CustomRecipe(pattern = "(.+)", valueKind = CustomValueKind.Text, decimals = 0)
        assertEquals(Brief.NoMatch, failure(text.copy(pattern = "zzz"), "abc").brief)
        assertEquals(Brief.BadText, failure(text.copy(pattern = "(?s)(.+)"), "a\u0007b").brief)
        // A later step that cannot render keeps the brief of its cause.
        val steps = text.copy(steps = listOf(RecipeStep("(b)(x)?", "\$2")))
        assertEquals(Brief.NoMatch, failure(steps, "ab").brief)
        // The message stays the full reason for the source preview.
        assertEquals("Pattern did not match.", failure(number, "none").message)
    }

    @Test fun httpFailuresCarryNoAddressInTheirBrief() {
        val failure = HttpFailure(ProblemKind.HttpStatus(503), Brief.http(503))
        assertEquals("HTTP 503", failure.brief)
        assertEquals("HTTP 503", failure.message)
    }

    @Test fun everyReadOfAKindAgreesOnItsTotalTimeout() {
        assertEquals(60_000L, CustomSourceKind.Http.timeoutMillis)
        listOf(CustomSourceKind.Attribute, CustomSourceKind.Document, CustomSourceKind.Process)
            .forEach { assertEquals(10_000L, it.timeoutMillis) }
    }
}
