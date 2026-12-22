package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PanelRefinementTest {
    private val a = PanelMetric.BatteryLevel
    private val b = PanelMetric.MemoryAvailable
    private val c = PanelMetric.CpuSystem
    private val original = PanelAppearance(
        visibleMetrics = setOf(a, b, c), labelRows = listOf(listOf(b, a), listOf(c)),
        labelColumnWidthsDp = listOf(90, 130),
    )

    @Test fun savedOrExportedLabelRowsAndColumnWidthsSurvive() {
        val profile = PanelProfile("rows", "Rows", content = ProfileContent(appearance = original))
        val collection = ProfileCollection(profile.id, listOf(profile))
        listOf(
            ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance,
            ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)).active.content.appearance,
        ).forEach { saved ->
            assertEquals(original.labelRows, saved.rows(false))
            assertEquals(original.labelColumnWidthsDp, saved.labelColumnWidthsDp)
        }
    }

    @Test fun gaugeEditsDoNotChangeTheLabelLayout() {
        val style = original.copy(gauges = setOf(a, b), gaugeRows = listOf(listOf(a), listOf(b)))
        listOf(
            style.withRows(true, listOf(listOf(b, a))),
            style.moveCard(b, true, 0, 0),
        ).forEach { changed ->
            assertEquals(original.labelRows, changed.labelRows)
            assertEquals(original.labelColumnWidthsDp, changed.labelColumnWidthsDp)
        }
    }

    @Test fun reorderingLabelsKeepsColumnWidthsAndDemand() {
        val reordered = original.withRows(false, listOf(listOf(c, b, a)))
        assertEquals(listOf(listOf(c, b, a)), reordered.rows(false))
        assertEquals(listOf(90, 130), reordered.labelColumnWidthsDp)
        assertEquals(original.requestedMetrics, reordered.requestedMetrics)
    }

    @Test fun geometryAndAlphaSettingsAreProfileLocalAndPortable() {
        val style = original.copy(
            minimumHeightDp = 93, gaugeSpacingDp = 16f,
            textBlockPaddingDp = 0, textBlockVerticalPaddingDp = 7, colorGaugeCaptions = true, textSp = 64f,
            charts = listOf(ChartLane(ChartSource.Equalizer)),
            palette = PanelPalette(background = 0L,
                sensors = mapOf(a to SensorPalette(0x12345678L, 0x80112233L))),
        )
        val profile = PanelProfile("test", "Test", content = ProfileContent(appearance = style))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }

    @Test fun defaultsRoundTrip() {
        val profile = PanelProfile("test", "Test", content = ProfileContent(PanelAppearance(widthDp = 280)))
        val style = ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance
        assertEquals(0, style.minimumHeightDp)
        assertEquals(1f, style.gaugeSpacingDp)
        assertEquals(4, style.textBlockPaddingDp)
        assertEquals(4, style.textBlockVerticalPaddingDp)
        assertFalse(style.colorGaugeCaptions)
        assertEquals(GaugeCaption.Text, style.gaugeCaption)
        assertEquals(profile.content.appearance, style)
    }

    @Test fun captionsAndMinimumHeightAreProfileLocalAndPortable() {
        val style = original.copy(gaugeCaption = GaugeCaption.None, colorGaugeCaptions = true, minimumHeightDp = 140)
        val profile = PanelProfile("caption", "Caption", content = ProfileContent(appearance = style))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertThrows(IllegalArgumentException::class.java) { style.copy(minimumHeightDp = 601) }
    }

    @Test fun heightIsTheLargerOfContentAndSliderNotTheirSum() {
        assertEquals(80, minimumPanelHeight(0, 80, 600))
        assertEquals(80, minimumPanelHeight(40, 80, 600))
        assertEquals(140, minimumPanelHeight(140, 80, 600))
        assertEquals(600, minimumPanelHeight(500, 700, 600))
        assertEquals(40, minimumPanelHeight(40, 0, 600))
    }

    @Test fun rangesRejectCorruptDataAndAcceptRequestedEndpoints() {
        listOf(1, 64).forEach { PanelAppearance(textSp = it.toFloat()) }
        listOf(0, 16).forEach { PanelAppearance(gaugeSpacingDp = it.toFloat()) }
        assertThrows(IllegalArgumentException::class.java) { original.copy(gaugeSpacingDp = 17f) }
        assertThrows(IllegalArgumentException::class.java) { original.copy(minimumHeightDp = -1) }
        assertThrows(IllegalArgumentException::class.java) { original.copy(textBlockPaddingDp = 25) }
        assertThrows(IllegalArgumentException::class.java) { original.copy(textBlockVerticalPaddingDp = 25) }
    }

    @Test fun placingASensorKeepsItsColor() {
        val unplaced = PanelAppearance(visibleMetrics = setOf(b))
        listOf(unplaced, unplaced.withSensorColor(a, SensorColorChannel.Color, 0x80336699L)).forEach { style ->
            listOf(style.withVisibility(a, true), style.withGauge(a, true), style.withChartAdded(a.chartSource()))
                .forEach { assertEquals(style.palette, it.palette) }
        }
    }

    @Test fun sensorColorsSurviveExport() {
        val first = original.withSensorColor(a, SensorColorChannel.Color, 0x80336699L)
        assertEquals(0x80336699L, first.staticArgb(a))
        val profile = PanelProfile("colors", "Colors", content = ProfileContent(appearance = first))
        assertEquals(first, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
    }
}
