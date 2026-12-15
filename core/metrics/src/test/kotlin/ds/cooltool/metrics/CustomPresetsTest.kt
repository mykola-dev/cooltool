package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CustomPresetsTest {

    private val meminfo = "MemTotal:        2013620 kB\nMemFree:           75976 kB\nCached:           524288 kB\nSwapFree:        1048576 kB\n"

    @Test fun everyPresetIsAValidSensorAndExtractsFromRealisticSources() {
        CustomPresets.all.forEach { preset ->
            val sensor = preset.sensor()
            assertEquals(preset.title, sensor.title)
            CompiledRecipe(sensor.recipe!!)
            preset.icon?.let { assertTrue(it.all(Char::isLetterOrDigit)) }
        }
        fun value(preset: CustomPreset, source: String) =
            CompiledRecipe(preset.recipe).evaluate(source.toByteArray()).value
        assertEquals(MetricValue.Number(1024.0), value(CustomPresets.SwapFree, meminfo))
        assertEquals(MetricValue.Number(42.5), value(CustomPresets.ThermalZone, "42500\n"))
    }

    @Test fun seedingAddsEnabledSensorsOutsideThePanelLayout() {
        val before = ProfileContent(PanelAppearance.fresh())
        val seeded = before.withCustomPresets()
        val custom = seeded.appearance.registry.customSensors
        assertEquals(CustomPresets.all.map { it.title }, custom.map { it.title })
        custom.forEach { sensor ->
            assertFalse(sensor.id in seeded.appearance.disabledMetrics)
            assertFalse(sensor.id in seeded.appearance.visibleMetrics)
            assertFalse(sensor.id in seeded.appearance.gauges)
            assertFalse(sensor.id in seeded.appearance.requestedMetrics)
            // Document text waits for a document to be picked.
            if (sensor.recipe?.sourceKind != CustomSourceKind.Document) assertNotNull(sensor.binding)
        }
        assertEquals(before.appearance.rows(false), seeded.appearance.rows(false))
        val thermal = custom.single { it.title == CustomPresets.ThermalZone.title }
        assertEquals(CustomPresets.ThermalZone.range, seeded.appearance.ranges[thermal.id])
        assertEquals("Temperature", seeded.appearance.sensorIcons[thermal.id])
        // Survives the local store round trip.
        val profile = PanelProfile("one", "One", content = seeded)
        val decoded = ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(ProfileCollection("one", listOf(profile))))
        assertEquals(seeded.appearance.registry, decoded.active.content.appearance.registry)
    }

    @Test fun inlineFlagsApply() {
        val inline = CompiledRecipe(CustomRecipe(pattern = "(?i)^value=(\\d+)$".let { "(?m)$it" }))
        assertEquals(MetricValue.Number(7.0), inline.evaluate("other\nVALUE=7\n".toByteArray()).value)
    }

    @Test fun definitionEditsReplaceInPlaceAndTextRetiresPlots() {
        val sensor = CustomPresets.ThermalZone.sensor()
        val added = PanelAppearance().withCustomSensorAdded(sensor)
            .let { it.withGauge(sensor.id, true).withVisibility(sensor.id, true) }
            .copy(ranges = mapOf(sensor.id to PlotRange(0.0, 100.0)))
            .withSensorPalette(sensor.id, SensorPalette(text = 0xFF00FF00L, alert = 0xFF0000FFL))
        val renamed = added.withCustomDefinition(sensor.copy(title = "SoC"), PlotRange(10.0, 90.0))
        assertEquals("SoC", renamed.registry[sensor.id].title)
        assertEquals(added.order, renamed.order)
        assertEquals(PlotRange(10.0, 90.0), renamed.ranges[sensor.id])
        assertTrue(sensor.id in renamed.gauges)
        val text = sensor.copy(unit = MetricUnit.Text,
            recipe = sensor.recipe!!.copy(valueKind = CustomValueKind.Text, formula = "", suffix = ""))
        val asText = renamed.withCustomDefinition(text, PlotRange(0.0, 1.0))
        assertFalse(sensor.id in asText.gauges)
        assertFalse(sensor.id in asText.ranges)
        assertTrue(sensor.id in asText.visibleMetrics)
        assertEquals(SensorPalette(text = 0xFF00FF00L), asText.palette.sensors[sensor.id])
        val removed = asText.withoutCustomSensor(sensor.id)
        assertFalse(sensor.id in removed.registry)
        assertFalse(sensor.id in removed.order)
        assertTrue(removed.palette.sensors.isEmpty())
    }

    @Test fun distributedColorsAreDistinctUntilThePaletteRunsOutAndSkipTransparent() {
        val appearance = ProfileContent(PanelAppearance.fresh()).withCustomPresets().appearance
        val swatches = listOf(0xFFFF0000L, 0x00000000L, 0xFF00FF00L, 0x80000000L, 0xFF0000FFL, 0xFF00FF00L)
        val colored = appearance.withDistributedColors(swatches)
        val opaque = listOf(0xFFFF0000L, 0xFF00FF00L, 0xFF0000FFL)
        val assigned = colored.order.map { colored.sensorColorOverride(it, SensorColorChannel.Color) }
        assertTrue(assigned.all { it in opaque })
        // The panel's first sensors get different colors.
        val first = colored.rows(false).flatten().take(3).map { colored.sensorColorOverride(it, SensorColorChannel.Color) }
        assertEquals(first.size, first.distinct().size)
        assertEquals(appearance, appearance.withDistributedColors(listOf(0x00000000L)))
    }
}
