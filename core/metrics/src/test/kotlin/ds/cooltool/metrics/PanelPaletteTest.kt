package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PanelPaletteTest {
    private val metric = PanelMetric.BatteryLevel

    @Test fun inheritanceIsIndependentAndClearingKeepsLayout() {
        val original = PanelAppearance(
            visibleMetrics = setOf(metric), gauges = setOf(metric),
            palette = PanelPalette(text = 0x80101010L, alert = 0L,
                sensors = mapOf(metric to SensorPalette(text = 0xFF123456L, alert = 0xFF112233L))),
        )
        val inherited = original.withSensorColor(metric, SensorColorChannel.Color, null)
        assertEquals(original.palette.text, inherited.staticArgb(metric))
        assertEquals(original.alertArgb(metric), inherited.alertArgb(metric))
        assertNull(inherited.sensorColorOverride(metric, SensorColorChannel.Color))
        assertEquals(original.visibleMetrics, inherited.visibleMetrics)
        assertEquals(original.gauges, inherited.gauges)
        val changedGlobal = inherited.copy(palette = inherited.palette.copy(text = 0L))
        assertEquals(0L, changedGlobal.staticArgb(metric))
        val local = changedGlobal.withSensorColor(metric, SensorColorChannel.Color, 0L)
        assertEquals(0L, local.sensorColorOverride(metric, SensorColorChannel.Color))
        assertEquals(0L, local.copy(palette = local.palette.copy(text = 0xFFFFFFFFL)).staticArgb(metric))
    }

    @Test fun alertDefaultsRespectLocalArgbIncludingTransparentGlobal() {
        val global = PanelAppearance(palette = PanelPalette(alert = 0L))
        assertEquals(0L, global.alertArgb(metric))
        assertEquals(DefaultAlertArgb, PanelAppearance().alertArgb(metric))
        val local = global.withSensorColor(metric, SensorColorChannel.Alert, 0x80443322L)
        assertEquals(0x80443322L, local.alertArgb(metric))
        assertEquals(global, local.withSensorColor(metric, SensorColorChannel.Alert, null))
    }

    @Test fun globalAlertColorRoundTrips() {
        val profile = PanelProfile("one", "Everyday", content = ProfileContent(
            PanelAppearance(palette = PanelPalette(alert = 0L))))
        val collection = ProfileCollection("one", listOf(profile))
        val document = ProfileCodec.export(profile)
        assertEquals(profile.content, ProfileCodec.decode(document).content)
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertThrows(IllegalArgumentException::class.java) { PanelPalette(alert = -1L) }
    }

    @Test fun hexSupportsOpaqueAndTransparentColorsWithoutInventingAlpha() {
        assertEquals(0xFF12ABCDL, parseArgb("#12abCD"))
        assertEquals(0L, parseArgb("#00000000"))
        assertEquals(0x8012ABCDL, parseArgb("#8012ABCD"))
        listOf("", "#", "#123", "#1234567", " #123456", "#GG1234", "-1234567").forEach { assertNull(parseArgb(it)) }
        listOf(0L, 0xFFFFFFFFL, 0x80123456L).forEach { assertEquals(it, parseArgb(formatArgb(it))) }
    }

    @Test fun hsvRoundTripsAllChannelsIncludingAlphaAndGray() {
        val random = java.util.Random(3)
        val colors = listOf(0L, 0xFFFFFFFFL, 0xFF000000L, 0x80FF0000L, 0xFF00FF00L,
            0xFF0000FFL, 0x80808080L) + List(1000) { random.nextInt().toLong() and 0xFFFFFFFFL }
        colors.forEach { assertEquals(formatArgb(it), it, HsvColor.from(it).argb()) }
        assertEquals(0xFFFF0000L, HsvColor(360f, 1f, 1f).argb())
        val blue = HsvColor(240f, 1f, 1f)
        assertEquals(blue, blue.copy(value = 0f).copy(value = 1f))
    }

    @Test fun overridesBeatDefaultsAndTransparentOverridesBeatEverything() {
        val defaults = PanelAppearance(palette = PanelPalette(text = 0x80111111L, alert = 0x80222222L))
        assertEquals(0x80111111L, defaults.staticArgb(metric))
        val custom = defaults.withSensorPalette(metric, SensorPalette(text = 0L, alert = 0L))
        assertEquals(0L, custom.staticArgb(metric))
        assertEquals(0L, custom.alertArgb(metric))
        assertEquals(0x80111111L, custom.staticArgb(PanelMetric.Clock))
        assertEquals(defaults, custom.withSensorPalette(metric, SensorPalette()))
    }

    @Test fun paletteRoundTripsLocallyAndPortablyWithoutChangingSamplingOrPositions() {
        val appearance = PanelAppearance(
            palette = PanelPalette(text = 0x80123456L, alert = 0L, background = 0x00443322L,
                chart = 0xFF112233L, sensors = mapOf(metric to SensorPalette(0L, 0x40123456L))))
        val profile = PanelProfile("one", "Everyday", content = ProfileContent(appearance))
        val collection = ProfileCollection("one", listOf(profile))
        val document = ProfileCodec.export(profile)
        assertEquals(profile.content, ProfileCodec.decode(document).content)
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }

    @Test fun invalidArgbAndTextSensorAlertsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { PanelPalette(text = -1) }
        assertThrows(IllegalArgumentException::class.java) { SensorPalette(alert = 0x100000000L) }
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(palette = PanelPalette(sensors = mapOf(PanelMetric.Clock to SensorPalette(alert = 0L))))
        }
        val document = ProfileCodec.export(PanelProfile("one", "One", content = ProfileContent(
            PanelAppearance(palette = PanelPalette(text = 0L)))))
        assertTrue("\"text\": 0" in document)
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decode(document.replace("\"text\": 0", "\"text\": 4294967296"))
        }
    }
}
