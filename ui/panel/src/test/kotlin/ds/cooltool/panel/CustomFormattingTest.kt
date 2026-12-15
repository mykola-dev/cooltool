package ds.cooltool.panel

import ds.cooltool.metrics.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CustomFormattingTest {
    @Test fun arbitraryUnitsPrecisionAndSharedTemplateDoNotRoundThePlotValue() {
        val sensor = CustomSensor(title = "Pressure", shortLabel = "P", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "(.+)", suffix = "kPa", decimals = 2))
        val registry = SensorRegistry(listOf(sensor))
        val style = PanelAppearance(registry = registry, visibleMetrics = setOf(sensor.id),
            readingTemplates = mapOf(sensor.id to "Air {value} {units}"))
        val sample = MetricSample.number(-12.3456, 10)
        assertEquals("Air -12.35 kPa", formatReadingText(sensor.id, sample, style, EnglishWords(), true))
        assertEquals(-12.3456, sample.plotValue()!!, 0.0)
        assertNull(plotRange(sensor.id, mapOf(sensor.id to sample), style))
        assertEquals("0 kPa", formatMetricValue(sensor.id, MetricValue.Number(-0.0), EnglishWords(), registry))
    }
    @Test fun customTextUsesTheSameTemplateAndCannotPlot() {
        val sensor = CustomSensor(title = "State", shortLabel = "S", unit = MetricUnit.Text,
            recipe = CustomRecipe(pattern = "(.+)", valueKind = CustomValueKind.Text))
        val registry = SensorRegistry(listOf(sensor))
        val style = PanelAppearance(registry = registry, visibleMetrics = setOf(sensor.id),
            readingTemplates = mapOf(sensor.id to "{{{value}}}"))
        assertEquals("{idle}", formatReadingText(sensor.id, MetricSample.label("idle", 1), style, EnglishWords(), true))
        assertFalse(supportsPlot(sensor.id, registry))
    }
}
