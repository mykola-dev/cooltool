package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ManualPanelLayoutTest {
    private val a = PanelMetric.MemoryAvailable
    private val b = PanelMetric.BatteryLevel
    private val c = PanelMetric.WifiSignal // Catalog order: a, b, c.
    private val original = PanelAppearance(visibleMetrics = setOf(a, b, c), gauges = setOf(a, b, c), widthDp = 280)

    @Test fun gaugeAndLabelRowsMoveIndependentlyAndDoNotChangeSampling() {
        val moved = original.moveCard(b, true, 1, 0)
        assertEquals(listOf(listOf(a, c), listOf(b)), moved.rows(true))
        assertEquals(listOf(listOf(a, b, c)), moved.rows(false))
        assertEquals(original.order, moved.order)
        assertEquals(original.requestedMetrics, moved.requestedMetrics)
        assertEquals(original.samplingIntervals(SamplingSettings()), moved.samplingIntervals(SamplingSettings()))
        val labels = moved.moveCard(c, false, 0, 0)
        assertEquals(listOf(listOf(c, a, b)), labels.rows(false))
        assertEquals(moved.rows(true), labels.rows(true))
    }

    @Test fun insertionBoundariesAndEmptySourceRowsAreHandled() {
        val earlier = original.moveCard(c, false, 0, 0)
        assertEquals(listOf(listOf(c, a, b)), earlier.rows(false))
        val later = earlier.moveCard(c, false, 0, 3)
        assertEquals(listOf(listOf(a, b, c)), later.rows(false))
        val split = original.moveCard(b, false, 1, 0)
        assertEquals(listOf(listOf(a, c), listOf(b)), split.rows(false))
        assertEquals(listOf(listOf(a, b, c)), split.moveCard(b, false, 0, 1).rows(false))
        assertEquals(original.rows(false), original.moveCard(b, false, 0, 2).rows(false))
    }

    @Test fun hiddenAndNewCardsHaveDeterministicPlacement() {
        val split = original.moveCard(b, false, 1, 0)
        val hidden = split.withVisibility(b, false)
        assertEquals(listOf(listOf(a, c)), hidden.rows(false))
        assertEquals(listOf(listOf(a, c)), hidden.labelRows)
        assertEquals(listOf(listOf(a, c, b)), hidden.withVisibility(b, true).rows(false))
        val added = split.withVisibility(PanelMetric.BatteryVoltage, true)
        assertEquals(listOf(b, PanelMetric.BatteryVoltage), added.rows(false).last())
    }

    @Test fun invalidRowsAndDropTargetsAreRejected() {
        listOf(listOf(emptyList()), listOf(listOf(a), listOf(a))).forEach { rows ->
            assertThrows(IllegalArgumentException::class.java) { original.copy(labelRows = rows) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            original.copy(gaugeRows = listOf(listOf(PanelMetric.Clock)))
        }
        assertThrows(IllegalArgumentException::class.java) { original.moveCard(a, false, 3, 0) }
        assertThrows(IllegalArgumentException::class.java) { original.moveCard(a, false, 0, 9) }
    }

    @Test fun widthGrowsButDoesNotShrinkAndNeverExceedsAvailableSpace() {
        val first = expandedPanelWidth(120, 180, 0, 400)
        val longer = expandedPanelWidth(120, 310, first, 400)
        assertEquals(180, first)
        assertEquals(310, longer)
        assertEquals(longer, expandedPanelWidth(120, 140, longer, 400))
        assertEquals(400, expandedPanelWidth(120, 900, longer, 400))
        assertEquals(100, expandedPanelWidth(120, 900, longer, 100))
        assertEquals(120, expandedPanelWidth(120, 80, 0, 400))
        assertEquals(0, expandedPanelWidth(120, 180, 0, 0))
    }

    @Test fun manualRowsRoundTrip() {
        val style = original.moveCard(a, true, 1, 0).moveCard(c, false, 1, 0)
        val profile = PanelProfile("manual", "Manual", content = ProfileContent(appearance = style))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertEquals(style, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
    }

    @Test fun malformedManualRowsAreNotSilentlyImported() {
        val profile = PanelProfile("manual", "Manual", content = ProfileContent(
            appearance = original.moveCard(a, true, 1, 0)))
        val encoded = ProfileCodec.export(profile)
        val root = Json.parseToJsonElement(encoded).jsonObject
        val body = root.getValue("profile").jsonObject
        val visual = body.getValue("appearance").jsonObject
        fun changed(rows: JsonElement) = JsonObject(root + ("profile" to JsonObject(body +
            ("appearance" to JsonObject(visual + ("labelRows" to rows)))))).toString()
        for (invalid in listOf("""[[]]""", """[["battery"],["battery"]]""", """[[12]]""")) {
            assertThrows(RuntimeException::class.java) { ProfileCodec.decode(changed(Json.parseToJsonElement(invalid))) }
        }
    }

    @Test fun customRowsAreRemappedAndCleaned() {
        val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "(.*)"))
        val content = ProfileContent().saveCustomSensor(sensor, true, true, false, PlotRange(0.0, 1.0), null)
        val manual = content.copy(appearance = content.appearance.moveCard(sensor.id, false, 1, 0)
            .moveCard(sensor.id, true, 1, 0))
        val fresh = manual.withFreshCustomIds()
        val newId = fresh.appearance.registry.customSensors.single().id
        assertNotEquals(sensor.id, newId)
        assertTrue(newId in fresh.appearance.labelRows.flatten())
        assertTrue(newId in fresh.appearance.gaugeRows.flatten())
        assertFalse(sensor.id in fresh.appearance.labelRows.flatten())
        val imported = ProfileCodec.decode(ProfileCodec.export(
            PanelProfile("custom", "Custom", content = manual))).content
        // Import itself keeps placements; the import flow hides sensors new to the library.
        assertTrue(imported.appearance.requestedMetrics.any { it.isCustom })
        val removed = manual.deleteCustomSensor(sensor.id)
        assertFalse(sensor.id in removed.appearance.labelRows.flatten())
        assertFalse(sensor.id in removed.appearance.gaugeRows.flatten())
        val text = sensor.copy(unit = MetricUnit.Text, recipe = sensor.recipe!!.copy(valueKind = CustomValueKind.Text))
        val edited = manual.saveCustomSensor(text, true, false, false, null, null)
        assertFalse(sensor.id in edited.appearance.gaugeRows.flatten())
        assertTrue(sensor.id in edited.appearance.labelRows.flatten())
    }
}
