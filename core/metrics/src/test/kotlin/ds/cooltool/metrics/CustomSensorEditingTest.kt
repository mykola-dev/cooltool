package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CustomSensorEditingTest {
    @Test fun newNumericSensorsHaveEditableBoundsForAlertsBeforeTheirFirstReading() {
        val number = CustomSensor(title = "New number", shortLabel = "N", unit = MetricUnit.Scalar)
        val style = ProfileContent().addCustomSensor(number).appearance
        assertEquals(PlotRange(0.0, 100.0), style.ranges[number.id])
        assertEquals(PlotRange(0.0, 100.0), plotRange(number.id, emptyMap(), style))
        assertFalse(number.id in style.visibleMetrics || number.id in style.gauges)
        val text = CustomSensor(title = "New text", shortLabel = "T", unit = MetricUnit.Text)
        assertFalse(text.id in style.withCustomSensorAdded(text).ranges)
        val preset = CustomPresets.KyivTemperature
        val added = ProfileContent().withCustomPresets(listOf(preset)).appearance
        assertEquals(preset.range, added.ranges[added.registry.customSensors.single().id])
        val swap = ProfileContent().withCustomPresets(listOf(CustomPresets.SwapFree)).appearance
        val id = swap.registry.customSensors.single().id
        assertEquals(DefaultCustomPlotRange, swap.ranges[id])
        assertFalse(swap.differsFromPreset(id))
        assertEquals(DefaultCustomPlotRange, swap.copy(ranges = emptyMap()).withPresetRestored(id).ranges[id])
    }

    private val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(pattern = "(.*)"))
    @Test fun argbReferencesRemapOnCopyAndImportAndAreCleanedOnTypeChangeAndDelete() {
        val created = ProfileContent().saveCustomSensor(sensor, true, true, true, PlotRange(-1.0, 1.0), null)
        val colors = SensorPalette(text = 0x80123456L, alert = 0x40FF0000L)
        val styled = created.copy(appearance = created.appearance.withSensorPalette(sensor.id, colors))
        val duplicate = styled.withFreshCustomIds()
        val id = duplicate.appearance.registry.customSensors.single().id
        assertNotEquals(sensor.id, id)
        assertEquals(mapOf(id to colors), duplicate.appearance.palette.sensors)
        val imported = ProfileCodec.decode(ProfileCodec.export(PanelProfile("one", "One", content = styled)))
            .content.withFreshCustomIds().let { it.withCustomSensorsHidden(it.appearance.registry.ids.filter(PanelMetric::isCustom).toSet()) }
        val importedId = imported.appearance.registry.customSensors.single().id
        assertEquals(mapOf(importedId to colors), imported.appearance.palette.sensors)
        assertFalse(importedId in imported.appearance.requestedMetrics)
        val text = sensor.copy(unit = MetricUnit.Text, recipe = sensor.recipe!!.copy(valueKind = CustomValueKind.Text))
        val edited = styled.saveCustomSensor(text, true, false, false, null, null)
        assertEquals(SensorPalette(text = colors.text), edited.appearance.palette.sensors[sensor.id])
        assertTrue(edited.deleteCustomSensor(sensor.id).appearance.palette.sensors.isEmpty())
    }

    @Test fun creationEditAndDeletionCommitEveryReferenceTogether() {
        val created = ProfileContent().saveCustomSensor(sensor, true, true, true, PlotRange(-1.0, 1.0), "X {value}")
        assertEquals(sensor, created.appearance.registry.customSensors.single())
        assertTrue(sensor.id in created.appearance.gauges)
        assertEquals(sensor.id, created.appearance.historyMetrics.firstOrNull())
        assertEquals("X {value}", created.appearance.readingTemplates[sensor.id])
        val styled = created.copy(appearance = created.appearance.withSensorPalette(sensor.id,
            SensorPalette(text = 0xFF654321L, alert = 0xFF123456L)),
            sampling = created.sampling.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(7500))))
        val text = sensor.copy(unit = MetricUnit.Text, recipe = sensor.recipe!!.copy(valueKind = CustomValueKind.Text))
        val edited = styled.saveCustomSensor(text, true, false, false, null, null)
        assertNull(edited.appearance.historyMetrics.firstOrNull())
        assertFalse(sensor.id in edited.appearance.gauges)
        assertFalse(sensor.id in edited.appearance.ranges)
        assertEquals(SensorPalette(text = 0xFF654321L), edited.appearance.palette.sensors[sensor.id])
        assertEquals(RefreshRate.Custom(7500), edited.sampling.overrides[sensor.id])
        assertEquals(styled.appearance.order, edited.appearance.order)
        val removed = edited.deleteCustomSensor(sensor.id)
        assertFalse(sensor.id in removed.appearance.registry)
        assertTrue(removed.sampling.overrides.isEmpty())
    }
    @Test fun numericPlotsRequireExplicitBoundsAndInvalidTemplateDoesNotReplaceContent() {
        val content = ProfileContent()
        assertThrows(IllegalArgumentException::class.java) {
            content.saveCustomSensor(sensor, true, true, false, null, null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            content.saveCustomSensor(sensor, true, false, false, null, "a\nb")
        }
        assertTrue(content.appearance.registry.customSensors.isEmpty())
    }
    @Test fun importKeepsBindingsButHidesNewSensors() {
        val bound = sensor.copy(binding = CustomBinding(CustomSourceKind.Attribute, "/proc/meminfo"))
        val content = ProfileContent().saveCustomSensor(bound, true, true, true, PlotRange(0.0, 1.0), null)
        val imported = content.withCustomSensorsHidden(setOf(bound.id))
        assertEquals(bound.binding, imported.appearance.registry.customSensors.single().binding)
        assertFalse(imported.appearance.requestedMetrics.any { it.isCustom })
        assertEquals(bound.binding, content.withFreshCustomIds().appearance.registry.customSensors.single().binding)
    }
}
