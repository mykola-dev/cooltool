package ds.cooltool.metrics

import java.util.Locale
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class NetworkUsageTest {
    private val first = PanelProfile("first", "Everyday")

    // ---- channel arithmetic ----

    @Test fun channelCounterIsAllMobileOrTheDifference() {
        assertEquals(1_000L, channelCounter(NetworkChannel.All, 1_000, 300))
        assertEquals(300L, channelCounter(NetworkChannel.Mobile, 1_000, 300))
        assertEquals(700L, channelCounter(NetworkChannel.WiFi, 1_000, 300))
    }

    @Test fun wifiNeverGoesNegativeAndNeedsBothCounters() {
        assertEquals(0L, channelCounter(NetworkChannel.WiFi, 1_000, 1_001))
        assertEquals(CounterUnsupported, channelCounter(NetworkChannel.WiFi, CounterUnsupported, 5))
        assertEquals(CounterUnsupported, channelCounter(NetworkChannel.WiFi, 5, CounterUnsupported))
        // Mobile alone does not need the total, and the total alone does not need mobile.
        assertEquals(5L, channelCounter(NetworkChannel.Mobile, CounterUnsupported, 5))
        assertEquals(5L, channelCounter(NetworkChannel.All, 5, CounterUnsupported))
    }

    @Test fun channelSettingsAreOnePerSensor() {
        val settings = NetworkSettings().withChannel(PanelMetric.NetworkRx, NetworkChannel.Mobile)
            .withChannel(PanelMetric.DataUsage, NetworkChannel.WiFi)
        assertEquals(NetworkChannel.Mobile, settings.channel(PanelMetric.NetworkRx))
        assertEquals(NetworkChannel.All, settings.channel(PanelMetric.NetworkTx))
        assertEquals(NetworkChannel.WiFi, settings.channel(PanelMetric.DataUsage))
        assertEquals(NetworkChannel.All, settings.channel(PanelMetric.BatteryLevel))
        assertTrue(NetworkSettings().isDefault)
        assertFalse(settings.isDefault)
        assertEquals(listOf(PanelMetric.NetworkRx, PanelMetric.NetworkTx, PanelMetric.DataUsage), channelMetrics)
    }

    // ---- data usage range and direction ----

    private val mobile = ChannelBytes(received = 100, sent = 10)
    private val wifi = ChannelBytes(received = 4_000, sent = 500)

    @Test fun dataUsageAddsDirectionsAndChannels() {
        fun usage(channel: NetworkChannel, direction: DataDirection) = dataUsageBytes(mobile, wifi, channel, direction)
        assertEquals(4_610L, usage(NetworkChannel.All, DataDirection.Total))
        assertEquals(4_100L, usage(NetworkChannel.All, DataDirection.Download))
        assertEquals(510L, usage(NetworkChannel.All, DataDirection.Upload))
        assertEquals(110L, usage(NetworkChannel.Mobile, DataDirection.Total))
        assertEquals(100L, usage(NetworkChannel.Mobile, DataDirection.Download))
        assertEquals(10L, usage(NetworkChannel.Mobile, DataDirection.Upload))
        assertEquals(4_500L, usage(NetworkChannel.WiFi, DataDirection.Total))
        assertEquals(4_000L, usage(NetworkChannel.WiFi, DataDirection.Download))
        assertEquals(500L, usage(NetworkChannel.WiFi, DataDirection.Upload))
    }

    @Test fun allIsAlwaysMobilePlusWifi() {
        DataDirection.entries.forEach { direction ->
            assertEquals(dataUsageBytes(mobile, wifi, NetworkChannel.Mobile, direction) +
                dataUsageBytes(mobile, wifi, NetworkChannel.WiFi, direction),
                dataUsageBytes(mobile, wifi, NetworkChannel.All, direction))
        }
    }

    @Test fun dataUsageIsTheGrowthOverTheBaselineAndNeverNegative() {
        val start = DataCounters(ChannelBytes(100, 10), ChannelBytes(1_000, 200))
        val now = DataCounters(ChannelBytes(150, 10), ChannelBytes(900, 260))
        assertEquals(DataCounters(ChannelBytes(50, 0), ChannelBytes(0, 60)), now - start)
        assertEquals(110L, dataUsageBytes(now - start, NetworkChannel.All, DataDirection.Total))
    }

    @Test fun theAnchorIsADayBeforeTheStartAndNeverBeforeTheEpoch() {
        assertEquals(5_000L, dataUsageAnchor(5_000 + DataUsageAnchorMillis))
        assertEquals(0L, dataUsageAnchor(5_000))
    }

    @Test fun theQueryWindowRunsFromTheStartToNowAndIsNeverEmptyOrReversed() {
        assertEquals(1_000L..5_000L, dataUsageWindow(1_000, 5_000))
        // A start in the future (the clock moved back) counts as now.
        assertEquals(5_000L..5_001L, dataUsageWindow(9_000, 5_000))
        assertEquals(5_000L..5_001L, dataUsageWindow(5_000, 5_000))
        assertEquals(0L..5_000L, dataUsageWindow(-3, 5_000))
    }

    @Test fun dataUsageRangeIsTheUsersPlanLimitAndPercentIsOfIt() {
        val policy = scalePolicy(PanelMetric.DataUsage)!!
        assertTrue(policy.adjustable)
        assertEquals(0.0, policy.fixedMinimum!!, 0.0)
        assertEquals(listOf(null, DisplayUnit.MiB, DisplayUnit.GiB, DisplayUnit.Percent), displayUnitOptions(PanelMetric.DataUsage))
        val gib = 1024.0 * 1024 * 1024
        val limit = PlotRange(0.0, 10 * gib)
        val appearance = PanelAppearance(ranges = mapOf(PanelMetric.DataUsage to limit))
        val sample = MetricSample.number(2.5 * gib, 0)
        assertEquals(limit, appearance.percentRange(PanelMetric.DataUsage, sample))
        assertEquals(0.25, limit.fraction(2.5 * gib), 1e-9)
        // Without a range of its own the suggested plan size is used.
        assertEquals(policy.suggested, PanelAppearance().percentRange(PanelMetric.DataUsage, sample))
        assertTrue(policy.maximumStops.zipWithNext().all { (a, b) -> a < b })
    }

    @Test fun dataUsageHasItsOwnCatalogEntry() {
        val descriptor = MetricCatalog[PanelMetric.DataUsage]
        assertEquals(MetricUnit.Bytes, descriptor.unit)
        assertEquals(10_000L, descriptor.recommendedMillis)
        assertEquals(5_000L, descriptor.minimumMillis)
        // The default interval is 10 s and a faster one is held to 5 s.
        assertEquals(10_000L, SamplingSettings().copy(overrides = mapOf(PanelMetric.DataUsage to RefreshRate.Recommended))
            .effectiveMillis(PanelMetric.DataUsage))
        assertEquals(5_000L, SamplingSettings().copy(overrides = mapOf(PanelMetric.DataUsage to RefreshRate.Custom(250)))
            .effectiveMillis(PanelMetric.DataUsage))
        val ids = SensorRegistry.BuiltIn.ids
        assertEquals(ids.indexOf(PanelMetric.NetworkTx) + 1, ids.indexOf(PanelMetric.DataUsage))
    }

    // ---- byte text ----

    @Test fun bytesPickTheirUnitBySize() {
        assertEquals(0.0 to "B", byteParts(0.0))
        assertEquals(512.0 to "B", byteParts(512.0))
        assertEquals(1.0 to "KiB", byteParts(1024.0))
        assertEquals(1.5 to "KiB", byteParts(1536.0))
        assertEquals(1.0 to "MiB", byteParts(1024.0 * 1024))
        assertEquals(1.0 to "GiB", byteParts(1024.0 * 1024 * 1024))
        // Beyond a TiB the unit stays GiB.
        assertEquals(2048.0 to "GiB", byteParts(2048.0 * 1024 * 1024 * 1024))
        // Nonsense never becomes text.
        assertEquals(0.0 to "B", byteParts(-5.0))
        assertEquals(0.0 to "B", byteParts(Double.NaN))
    }

    @Test fun bytesFormatWithTheUnitsOwnPrecision() {
        val us = Locale.US
        assertEquals("0 B", formatBytes(0.0, us))
        assertEquals("900 B", formatBytes(900.0, us))
        assertEquals("2 KiB", formatBytes(1536.0, us)) // KiB are whole
        assertEquals("12.3 MiB", formatBytes(12.34 * 1024 * 1024, us))
        assertEquals("1.23 GiB", formatBytes(1.234 * 1024 * 1024 * 1024, us))
        assertEquals("1.234,57 GiB", formatBytes(1234.567 * 1024 * 1024 * 1024, Locale.GERMANY))
        assertEquals("1,234.57 GiB", formatBytes(1234.567 * 1024 * 1024 * 1024, us))
        assertEquals("12.3" to "MiB", formatByteParts(12.34 * 1024 * 1024, us))
    }

    @Test fun channelsAndDirectionRoundTripLocallyAndPortably() {
        val network = NetworkSettings(NetworkChannel.Mobile, NetworkChannel.WiFi, NetworkChannel.Mobile, DataDirection.Upload)
        val content = ProfileContent(sampling = SamplingSettings(network = network))
        val value = first.copy(content = content)
        val document = ProfileCodec.export(value)
        assertEquals(network, ProfileCodec.decode(document).content.sampling.network)
        // Local storage keeps them too; the start time is not in the profile at all.
        val local = ProfileCodec.encodeCollection(ProfileCollection("first", listOf(value)))
        assertEquals(network, ProfileCodec.decodeCollection(local).profiles.single().content.sampling.network)
        assertFalse(document.contains("since"))
    }

    @Test fun aPlacedDataUsageRowRoundTrips() {
        val value = first.copy(content = ProfileContent(PanelAppearance(visibleMetrics = setOf(PanelMetric.DataUsage))))
        val document = ProfileCodec.export(value)
        assertTrue(PanelMetric.DataUsage in ProfileCodec.decode(document).content.appearance.visibleMetrics)
    }
}
