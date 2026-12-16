package ds.cooltool.panel

import ds.cooltool.metrics.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CpuFormattingTest {
    @Test fun unitsFollowTheSampleNotTheStaticCatalog() {
        val metric = PanelMetric.CpuSystem
        fun formatted(method: CpuMethod, value: Double = 2.5) =
            formatSampleValue(metric, MetricSample.number(value, 0).copy(cpuMethod = method), EnglishWords())
        assertEquals("2.5%", formatted(CpuMethod.KernelTime))
        assertEquals("2.5%", formatted(CpuMethod.IdleEstimate))
        assertEquals("2.5%", formatted(CpuMethod.SchedulerEstimate))
        assertEquals("2.5%", formatted(CpuMethod.LoadAverage))
        assertEquals("50%", formatted(CpuMethod.LoadAverage, 50.0))
        assertTrue(formatted(CpuMethod.LoadAverage).contains("%"))
        val raw = MetricSample.number(50.0, 0).copy(cpuMethod = CpuMethod.LoadAverage,
            cpuRawValue = 4.0, cpuReference = 8.0, cpuShowRaw = true)
        assertEquals("4 tasks", formatSampleValue(metric, raw, EnglishWords()))
        assertEquals("50%", formatSampleValue(metric, raw.copy(cpuShowRaw = false), EnglishWords()))
        assertEquals("20 tasks", formatSampleValue(metric,
            raw.copy(cpuMethod = CpuMethod.LoadAverage, value = MetricValue.Number(100.0), cpuRawValue = 20.0), EnglishWords()))
    }

    @Test fun rawTextModeIsExclusiveAndDoesNotChangeGaugeOrChartValues() {
        val metric = PanelMetric.CpuSystem
        val sample = MetricSample.number(50.0, 0).copy(cpuMethod = CpuMethod.LoadAverage,
            cpuRawValue = 4.0, cpuReference = 8.0, cpuShowRaw = true)
        val text = formatSampleValue(metric, sample, EnglishWords())
        assertFalse(text.contains("%"))
        assertEquals(50.0, sample.plotValue()!!, 0.0)
        assertEquals(PlotRange(0.0, 100.0), plotRange(metric, mapOf(metric to sample), PanelAppearance()))
        assertEquals("—", formatSampleValue(metric, sample.copy(cpuRawValue = null), EnglishWords()))
        assertEquals("25%", formatSampleValue(metric, sample.copy(cpuMethod = CpuMethod.SchedulerEstimate,
            cpuRawValue = 25.0, value = MetricValue.Number(25.0)), EnglishWords()))
        assertEquals("1,500 MHz", formatSampleValue(PanelMetric.CpuFrequency,
            MetricSample.number(1500.0, 0).copy(cpuShowRaw = true), EnglishWords()))
    }
}

class DisplayUnitFormattingTest {
    @Test fun convertsNativeReadingsAndNeverInventsAPercentage() {
        val ram = MetricSample.number(4627.2, 0)
        assertEquals("4,627 MiB", formatSampleValue(PanelMetric.MemoryAvailable, ram, EnglishWords()))
        assertEquals("4.5 GiB", formatSampleValue(PanelMetric.MemoryAvailable, ram, EnglishWords(), unit = DisplayUnit.GiB))
        assertEquals("4.5" to "GiB", formatSampleParts(PanelMetric.MemoryAvailable, ram, EnglishWords(), unit = DisplayUnit.GiB))
        assertEquals("—", formatSampleValue(PanelMetric.MemoryAvailable, ram, EnglishWords(), unit = DisplayUnit.Percent))
        assertEquals("41%", formatSampleValue(PanelMetric.MemoryAvailable, ram.copy(capacity = 11297.0), EnglishWords(), unit = DisplayUnit.Percent))
        val used = MetricSample.number(1.25 * 1024 * 1024 * 1024, 0)
        assertEquals("1.25 GiB", formatSampleValue(PanelMetric.DataUsage, used, EnglishWords(), unit = DisplayUnit.GiB))
        assertEquals("1,280" to "MiB", formatSampleParts(PanelMetric.DataUsage, used, EnglishWords(), unit = DisplayUnit.MiB))
        assertEquals("1.5 MiB/s", formatSampleValue(PanelMetric.NetworkRx, MetricSample.number(1536.0, 0), EnglishWords(), unit = DisplayUnit.MiBPerSecond))
        assertEquals("4.04 V", formatSampleValue(PanelMetric.BatteryVoltage, MetricSample.number(4.041, 0), EnglishWords()))
    }
}
