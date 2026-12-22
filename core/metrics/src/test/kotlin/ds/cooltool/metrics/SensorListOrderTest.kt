package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class SensorListOrderTest {
    @Test fun storedOrderComesFirstAndUnknownSensorsFollowInCatalogOrder() {
        val catalog = listOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable, PanelMetric.CpuSystem, PanelMetric.Clock)
        assertEquals(catalog, catalog.arrangedBy(emptyList()))
        assertEquals(listOf(PanelMetric.CpuSystem, PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable, PanelMetric.Clock),
            catalog.arrangedBy(listOf("cpu_system", "battery", "gone_sensor")))
        assertEquals(listOf(1, 3, 2), listOf(1, 2, 3).moved(2, 1))
        assertEquals(listOf(1, 2, 3), listOf(1, 2, 3).moved(0, 5))
    }

    @Test fun pickersFollowTheStoredOrderAndKeepCustomSensorsLast() {
        val custom = CustomPresets.SwapFree.sensor()
        val style = PanelAppearance.fresh().withCustomSensorAdded(custom)
        val order = listOf(PanelMetric.CpuSystem, PanelMetric.Audio, PanelMetric.BatteryLevel)
        val keys = order.map { it.storageKey }
        val listed = style.listedSensors.arrangedBy(keys)
        assertEquals(order, listed.take(3))
        assertEquals(custom.id, listed.last())
        assertEquals(listed.filter { supportsPlot(it, style.registry) }.map { it.chartSource() }, style.chartSources(keys))
        assertEquals(style.chartSources().toSet(), style.chartSources(keys).toSet())
    }

    @Test fun aDuplicateCopiesDefinitionStyleAndCadenceButIsOffAndNotOnThePanel() {
        val original = CustomPresets.SwapFree.sensor()
        val other = CustomPresets.LoadAverage.sensor()
        val style = PanelAppearance.fresh().withCustomSensorAdded(original).withCustomSensorAdded(other)
            .withVisibility(original.id, true).withGauge(original.id, true)
            .withShortLabel(original.id, "SX", original.shortLabel)
            .copy(ranges = mapOf(original.id to PlotRange(0.0, 8.0)), sensorIcons = mapOf(original.id to "Memory"))
        val content = ProfileContent(style, SamplingSettings(overrides = mapOf(original.id to RefreshRate.Custom(7_000))))
        val copyId = PanelMetric.newCustom()
        val copied = content.withCustomSensorDuplicated(original.id, "Free swap copy", copyId)
        val result = copied.appearance
        assertEquals(listOf(original.id, copyId, other.id), result.registry.customSensors.map { it.id })
        val copy = result.registry.customSensors[1]
        assertEquals("Free swap copy", copy.title)
        assertEquals(original.recipe, copy.recipe)
        assertEquals(original.binding, copy.binding)
        assertEquals(PlotRange(0.0, 8.0), result.ranges[copyId])
        assertEquals("SX", result.shortLabels[copyId])
        assertEquals("Memory", result.sensorIcons[copyId])
        assertEquals(RefreshRate.Custom(7_000), copied.sampling.overrides[copyId])
        assertTrue(copyId in result.disabledMetrics)
        assertFalse(copyId in result.visibleMetrics || copyId in result.gauges || copyId in result.historyMetrics)
        assertTrue(result.rows(false).flatten().none { it == copyId })
        // The original is untouched; deleting the copy leaves the profile as it was.
        assertEquals(style.withCustomSensorMoved(original.id, 0), style)
        assertEquals(content.appearance, copied.deleteCustomSensor(copyId).appearance.copy(order = style.order))
    }
}
