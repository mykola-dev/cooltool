package ds.cooltool.panel

import ds.cooltool.metrics.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ReadingTextTest {
    private val metric = PanelMetric.BatteryLevel
    private val custom = PanelAppearance(readingTemplates = mapOf(metric to "Battery [{value}{units}]"))

    @Test fun untouchedLabelsRetainCompactAndFullDefaultsAndOverridesApplyToBoth() {
        val sample = MetricSample.number(42.0, 0)
        assertEquals("42%", formatReadingText(metric, sample, PanelAppearance(), EnglishWords(), true))
        assertEquals("Battery: 42%", formatReadingText(metric, sample, PanelAppearance(), EnglishWords(), false))
        listOf(true, false).forEach {
            assertEquals("Battery [42%]", formatReadingText(metric, sample, custom, EnglishWords(), it))
        }
    }

    @Test fun missingAndTextValuesRemainExplicitWhileAStaleValueShowsNormally() {
        assertEquals("Battery [—]", formatReadingText(metric, MetricSample.unavailable("missing", Brief.NoData), custom, EnglishWords(), true))
        // A value older than its interval has no mark: it reads like a fresh one (only the sensor page says Stale).
        assertEquals("Battery [42%]", formatReadingText(metric,
            MetricSample.number(42.0, 0).copy(state = SampleState.Stale), custom, EnglishWords(), true))
        assertEquals("[Charging]", formatReadingText(PanelMetric.BatteryStatus,
            MetricSample(value = MetricValue.Label("Charging"), state = SampleState.Ready),
            custom.copy(readingTemplates = mapOf(PanelMetric.BatteryStatus to "[{value}]")), EnglishWords(), true))
    }

    @Test fun aStaleReadingRendersExactlyLikeAReadyOne() {
        val ready = MetricSample.number(42.0, 0)
        val stale = ready.copy(state = SampleState.Stale, reason = "Fresh reading is late")
        listOf(PanelAppearance(), custom).forEach { appearance ->
            listOf(true, false).forEach { compact ->
                assertEquals(formatReadingText(metric, ready, appearance, EnglishWords(), compact),
                    formatReadingText(metric, stale, appearance, EnglishWords(), compact))
                assertEquals(readingParts(metric, ready, appearance, EnglishWords(), compact),
                    readingParts(metric, stale, appearance, EnglishWords(), compact))
            }
            assertEquals(spokenLabel(metric, ready, appearance, EnglishWords()), spokenLabel(metric, stale, appearance, EnglishWords()))
        }
        assertEquals(ready.plotValue(), stale.plotValue())
        assertEquals(PanelAppearance().sensorArgb(metric, ready), PanelAppearance().sensorArgb(metric, stale))
    }

    @Test fun cpuRawModeRemainsExclusiveAndNumericPlotValuesAreUnchanged() {
        val cpu = PanelMetric.CpuSystem
        val sample = MetricSample.number(50.0, 0).copy(cpuMethod = CpuMethod.LoadAverage,
            cpuRawValue = 4.0, cpuReference = 8.0, cpuShowRaw = true)
        val appearance = custom.copy(readingTemplates = mapOf(cpu to "CPU [{value}{units}]"))
        assertEquals("CPU [4 tasks]", formatReadingText(cpu, sample, appearance, EnglishWords(), true))
        assertEquals("CPU [50%]", formatReadingText(cpu, sample.copy(cpuShowRaw = false), appearance, EnglishWords(), true))
        assertEquals(50.0, sample.plotValue()!!, 0.0)
    }
}
