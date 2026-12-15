package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class ConstructorRevisionTest {
    private val a = PanelMetric.BatteryLevel
    private val b = PanelMetric.MemoryAvailable
    private val c = PanelMetric.CpuSystem
    private val initial = PanelAppearance(visibleMetrics = setOf(a, b, c),
        labelRows = listOf(listOf(a, b), listOf(c)))

    @Test fun changingColumnWidthNeverBorrowsFromNeighborsOrChangesRows() {
        val fixed = initial
        assertEquals(listOf(80, 80), listOf(0, 1).map(fixed::labelColumnWidth))
        val wide = fixed.withLabelColumnWidth(0, 160)
        assertEquals(listOf(160, 80), listOf(0, 1).map(wide::labelColumnWidth))
        assertEquals(fixed.labelRows, wide.labelRows)
        assertEquals(fixed.requestedMetrics, wide.requestedMetrics)
        assertEquals(listOf(22), wide.withLabelColumnWidth(0, 22).labelColumnWidthsDp)
        assertEquals(listOf(160, 80, 80, 140), wide.withLabelColumnWidth(3, 140).labelColumnWidthsDp)
        assertThrows(IllegalArgumentException::class.java) { wide.withLabelColumnWidth(0, 21) }
        assertThrows(IllegalArgumentException::class.java) { wide.withLabelColumnWidth(-1, 80) }
    }

    @Test fun columnsNarrowerThan32dpRoundTrip() {
        val narrow = initial.withLabelColumnWidth(0, 22)
        val document = ProfileCodec.export(PanelProfile("n", "N", content = ProfileContent(narrow)))
        assertEquals(narrow, ProfileCodec.decode(document).content.appearance)
    }

    @Test fun movesPreserveExplicitRowsAndDestinationWidths() {
        val fixed = initial.withLabelColumnWidth(1, 140)
        val moved = fixed.moveCard(c, false, 0, 1)
        assertEquals(listOf(listOf(a, c, b)), moved.rows(false))
        assertEquals(140, moved.labelColumnWidth(1))
        assertEquals(80, moved.labelColumnWidth(2))
        val profile = PanelProfile("moved", "Moved", content = ProfileContent(appearance = moved))
        assertEquals(moved, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
    }

    @Test fun zeroMinimumAndTenHighGaugesArePortableWithoutZeroWidthAssumptions() {
        val style = initial.withLabelColumnWidth(0, 140).copy(
            widthDp = 0, gaugeHeightDp = 10, alerts = mapOf(a to SensorAlert(below = 0.0)),
            palette = PanelPalette(sensors = mapOf(a to SensorPalette(alert = 0xFF123456L))))
        val profile = PanelProfile("fixture", "Fixture", content = ProfileContent(appearance = style))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        assertEquals(100, expandedPanelWidth(0, 100, 0, 400))
        assertThrows(IllegalArgumentException::class.java) { style.copy(widthDp = -1) }
        assertThrows(IllegalArgumentException::class.java) { style.copy(gaugeHeightDp = 9) }
        assertThrows(IllegalArgumentException::class.java) { style.copy(labelColumnWidthsDp = listOf(601)) }
    }

    @Test fun gaugesUseBottomOriginWithIndependentMagnitudeBoundsAndNoInventedReference() {
        val temperature = PlotRange(-20.0, 80.0)
        assertEquals(.5, gaugeFillFraction(30.0, temperature, false)!!, .00001)
        val current = PlotRange(-2000.0, 1000.0)
        assertEquals(.5, gaugeFillFraction(500.0, current, true)!!, .00001)
        assertEquals(.5, gaugeFillFraction(-1000.0, current, true)!!, .00001)
        assertEquals(0.0, gaugeFillFraction(0.0, current, true)!!, .00001)
        assertEquals(1.0, gaugeFillFraction(-3000.0, current, true)!!, .00001)
        assertNull(gaugeFillFraction(-1.0, PlotRange(0.0, 10.0), true))
        assertNull(gaugeFillFraction(Double.NaN, current, true))
    }

    @Test fun customMagnitudeSettingsRemapAndCleanUpAtomically() {
        val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "(.*)"))
        val content = ProfileContent().saveCustomSensor(sensor, true, true, false, PlotRange(-1.0, 1.0), null)
        val styled = content.copy(appearance = content.appearance.copy(
            alerts = mapOf(sensor.id to SensorAlert(above = 0.5)),
            palette = PanelPalette(sensors = mapOf(sensor.id to SensorPalette(text = 0xFF654321L, alert = 0xFF123456L)))))
        val fresh = styled.withFreshCustomIds()
        val id = fresh.appearance.registry.customSensors.single().id
        assertEquals(mapOf(id to SensorAlert(above = 0.5)), fresh.appearance.alerts)
        assertEquals(mapOf(id to SensorPalette(0xFF654321L, 0xFF123456L)), fresh.appearance.palette.sensors)
        val imported = ProfileCodec.decode(ProfileCodec.export(PanelProfile("custom", "Custom", content = styled))).content
        // Import itself keeps placements; the import flow hides sensors new to the library.
        assertTrue(imported.appearance.requestedMetrics.any { it.isCustom })
        assertEquals(styled.appearance.alerts, imported.appearance.alerts)
        val deleted = styled.deleteCustomSensor(sensor.id)
        assertTrue(deleted.appearance.alerts.isEmpty())
        assertTrue(deleted.appearance.palette.sensors.isEmpty())
        val text = sensor.copy(unit = MetricUnit.Text, recipe = sensor.recipe!!.copy(valueKind = CustomValueKind.Text))
        val edited = styled.saveCustomSensor(text, true, false, false, null, null)
        assertTrue(edited.appearance.alerts.isEmpty())
        // A text sensor keeps its color but has no Alert.
        assertEquals(mapOf(sensor.id to SensorPalette(text = 0xFF654321L)), edited.appearance.palette.sensors)
    }
}
