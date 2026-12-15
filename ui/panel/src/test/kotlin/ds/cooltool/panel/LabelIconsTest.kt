package ds.cooltool.panel

import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.NoIcon
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LabelIconsTest {
    private val sample = MetricSample.number(5.0, 1)
    private val metric = PanelMetric.BatteryVoltage

    @Test fun defaultTemplateShowsIconValueAndUnit() {
        val (icon, text) = labelParts(metric, sample, PanelAppearance(), EnglishWords())
        assertEquals(CockpitIcon.Voltage, icon)
        assertEquals("5V", text) // Icon spacing, not template text, separates them.
    }

    @Test fun whitespaceNextToTheIconIsDropped() {
        val spaced = PanelAppearance(readingTemplates = mapOf(metric to "{label}  {icon} {value}"))
        assertEquals(LabelText("BV", icon = true, "5"), labelText(metric, sample, spaced, EnglishWords()))
        val trailing = PanelAppearance(readingTemplates = mapOf(metric to "{value} {icon}"))
        assertEquals(LabelText("5", icon = true, ""), labelText(metric, sample, trailing, EnglishWords()))
    }

    @Test fun aMissingIconLeavesOneSpaceOnlyBetweenTexts() {
        val none = PanelAppearance(sensorIcons = mapOf(metric to NoIcon))
        assertEquals(null to "5V", labelParts(metric, sample, none, EnglishWords()))
        val after = none.copy(readingTemplates = mapOf(metric to "{value} {icon}"))
        assertEquals("5", labelParts(metric, sample, after, EnglishWords()).second)
        val between = none.copy(readingTemplates = mapOf(metric to "{label}{icon}{value}"))
        assertEquals("BV 5", labelParts(metric, sample, between, EnglishWords()).second)
    }

    @Test fun templatesWithoutIconAndNoIconChoiceHaveNoIcon() {
        val template = PanelAppearance(readingTemplates = mapOf(metric to "{label}:{value} {units}"))
        assertEquals(null to "BV:5 V", labelParts(metric, sample, template, EnglishWords()))
        assertNull(labelParts(metric, sample, PanelAppearance(sensorIcons = mapOf(metric to NoIcon)), EnglishWords()).first)
    }

    @Test fun chosenIconReplacesTheDefault() {
        val appearance = PanelAppearance(sensorIcons = mapOf(metric to CockpitIcon.Cpu.name))
        assertEquals(CockpitIcon.Cpu, appearance.sensorIcon(metric))
    }
}
