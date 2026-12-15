package ds.cooltool.panel

import ds.cooltool.metrics.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CustomSensorFormattingTest {
    @Test fun dynamicMetadataAndTemplatesFormatWithoutBuiltInCatalogLookup() {
        val sensor = CustomSensor(title = "OEM current", shortLabel = "X", unit = MetricUnit.Milliamps)
        val appearance = PanelAppearance(registry = SensorRegistry(listOf(sensor)),
            visibleMetrics = setOf(sensor.id), readingTemplates = mapOf(sensor.id to "OEM {value} {units}"))
        // Pure renderer fixture only: no real source or verified measurement is implied.
        assertEquals("OEM -12.5 mA", formatReadingText(sensor.id, MetricSample.number(-12.5, 1),
            appearance, EnglishWords(), true))
        // A sensor without any recipe has no On error text yet.
        assertEquals("OEM — ", formatReadingText(sensor.id, MetricSample.unavailable("Unbound", Brief.Unbound),
            appearance, EnglishWords(), true))
        assertEquals("OEM unavailable ", formatReadingText(sensor.id, MetricSample.unavailable("Unbound", Brief.Unbound),
            appearance, EnglishWords(), false))
    }

    @Test fun everyCustomSourceKindShowsItsErrorTextInPlaceOfAFailedValue() {
        CustomSourceKind.entries.forEach { kind ->
            val recipe = CustomRecipe(sourceKind = kind, pattern = "([0-9.]+)", errorText = "n/a",
                source = PanelMetric.BatteryLevel.takeIf { kind == CustomSourceKind.Derived })
            val sensor = CustomSensor(title = "Web", shortLabel = "W", unit = MetricUnit.Scalar, recipe = recipe)
            val appearance = PanelAppearance(registry = SensorRegistry(listOf(sensor)),
                visibleMetrics = setOf(sensor.id), readingTemplates = mapOf(sensor.id to "{label} {value}"))
            val failed = MetricSample.unavailable("HTTP 503", Brief.http(503))
            assertEquals("$kind", "W n/a", formatReadingText(sensor.id, failed, appearance, EnglishWords(), true))
            assertEquals("$kind", "W n/a", formatReadingText(sensor.id, failed, appearance, EnglishWords(), false))
            assertEquals("Web: W n/a", spokenLabel(sensor.id, failed, appearance, EnglishWords()))
            // A denied read is a failed read too.
            assertEquals("W n/a", formatReadingText(sensor.id, MetricSample.permission("Denied"), appearance, EnglishWords(), true))
            // A good reading and the default text are untouched; the default is the dash.
            assertEquals("W 7", formatReadingText(sensor.id, MetricSample.number(7.0, 1), appearance, EnglishWords(), true))
            val plain = appearance.copy(registry = SensorRegistry(listOf(sensor.copy(recipe = recipe.copy(errorText = DefaultErrorText)))))
            assertEquals("W —", formatReadingText(sensor.id, failed, plain, EnglishWords(), true))
        }
    }

    @Test fun aBuiltInSensorKeepsTheUnavailableWording() {
        val appearance = PanelAppearance()
        val failed = MetricSample.unavailable("x", Brief.NoData)
        assertTrue(formatReadingText(PanelMetric.BatteryLevel, failed, appearance, EnglishWords(), false).endsWith("unavailable"))
        assertTrue(formatReadingText(PanelMetric.BatteryLevel, failed, appearance, EnglishWords(), true).endsWith("—"))
    }

    @Test fun aStaleValueShowsAsTheNormalValueInTheCompactAndFullForms() {
        val recipe = CustomRecipe(pattern = "([0-9.]+)", suffix = " °C")
        val sensor = CustomSensor(title = "Temp", shortLabel = "T", unit = MetricUnit.Scalar, recipe = recipe)
        val appearance = PanelAppearance(registry = SensorRegistry(listOf(sensor)), visibleMetrics = setOf(sensor.id))
        val fresh = MetricSample.number(3.4, 1)
        val stale = fresh.copy(state = SampleState.Stale, reason = "A read is taking longer than the interval")
        listOf(true, false).forEach { compact ->
            val shown = formatReadingText(sensor.id, stale, appearance, EnglishWords(), compact)
            assertEquals(formatReadingText(sensor.id, fresh, appearance, EnglishWords(), compact), shown)
            assertFalse(shown, shown.contains("stale", ignoreCase = true))
            assertFalse(shown, shown.contains("await", ignoreCase = true))
        }
        val templated = appearance.copy(readingTemplates = mapOf(sensor.id to "{value}{units}"))
        assertEquals(formatReadingText(sensor.id, fresh, templated, EnglishWords(), true),
            formatReadingText(sensor.id, stale, templated, EnglishWords(), true))
        // The list's live value is the same formatter.
        assertEquals(appearance.formatReading(sensor.id, fresh, EnglishWords()), appearance.formatReading(sensor.id, stale, EnglishWords()))
    }
}
