package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class DisplayScalesTest {
    @Test fun knownBoundsHaveNoWheelsAndWellKnownDefaultsAreAuto() {
        listOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable, PanelMetric.StorageAvailable, PanelMetric.CpuProcess,
            PanelMetric.CpuSystem, PanelMetric.CpuHeadroom, PanelMetric.CellSignal).forEach {
            assertFalse(it.storageKey, scalePolicy(it)!!.adjustable)
        }
        listOf(PanelMetric.BatteryVoltage, PanelMetric.WifiSignal, PanelMetric.CpuFrequency).forEach {
            assertTrue(it.storageKey, scalePolicy(it)!!.auto && scalePolicy(it)!!.adjustable)
        }
        listOf(PanelMetric.NetworkRx, PanelMetric.BatteryTemperature, PanelMetric.BatteryCurrent,
            PanelMetric.GnssSatellites).forEach {
            assertFalse(it.storageKey, scalePolicy(it)!!.auto)
        }
        assertNull(scalePolicy(PanelMetric.BatteryVoltage)!!.fixedMinimum)
        assertEquals(PlotRange(0.0, 10.0), scalePolicy(PanelMetric.GnssSatellites)!!.suggested)
        assertNull(scalePolicy(PanelMetric.BatteryStatus))
    }

    @Test fun autoBoundsFeedThePlotRange() {
        val style = PanelAppearance()
        assertEquals(LithiumIonVoltage, plotRange(PanelMetric.BatteryVoltage, emptyMap(), style))
        assertEquals(WifiRssiRange, plotRange(PanelMetric.WifiSignal, emptyMap(), style))
        assertEquals(PlotRange(0.0, 100.0), plotRange(PanelMetric.CpuProcess, emptyMap(), style))
        val frequency = MetricSample.number(1200.0, 0).copy(cpuReference = 3000.0)
        assertEquals(PlotRange(0.0, 3000.0), plotRange(PanelMetric.CpuFrequency, mapOf(PanelMetric.CpuFrequency to frequency), style))
        assertEquals(PlotRange(0.0, 4096.0), plotRange(PanelMetric.MemoryAvailable,
            mapOf(PanelMetric.MemoryTotal to MetricSample.number(4096.0, 0)), style))
        val custom = style.copy(ranges = mapOf(PanelMetric.BatteryVoltage to PlotRange(3.5, 4.2)))
        assertEquals(PlotRange(3.5, 4.2), plotRange(PanelMetric.BatteryVoltage, emptyMap(), custom))
    }

    @Test fun rateDetentsAreRoundKibBelowTenThousandThenWholeMib() {
        val stops = scalePolicy(PanelMetric.NetworkRx)!!.maximumStops
        assertEquals(1.0, stops.first(), 0.0)
        assertEquals(1_024_000.0, stops.last(), 0.0) // 1 KiB/s to 1000 MiB/s
        assertTrue(stops.filter { it in 10.0..9_999.0 }.all { it == Math.rint(it) })
        stops.filter { it >= 10_000 }.forEach { assertEquals(0.0, (it / 1024) % 1, 0.0) }
        assertEquals(stops.sorted(), stops)
        assertTrue(10_240.0 in stops)
    }

    @Test fun obviousMinimumIsImplicitAndInvalidEditsAreRejected() {
        val memory = scalePolicy(PanelMetric.MemoryAvailable)!!
        assertEquals(PlotRange(0.0, 512.0), memory.withMaximum(PlotRange(0.0, 8192.0), 512.0))
        assertNull(memory.withMinimum(PlotRange(0.0, 8192.0), 100.0))
        val wifi = scalePolicy(PanelMetric.WifiSignal)!!
        assertEquals(PlotRange(-90.0, -30.0), wifi.withMinimum(PlotRange(-100.0, -30.0), -90.0))
        assertNull(wifi.withMinimum(PlotRange(-100.0, -50.0), -40.0))
    }

    @Test fun logStopsAreMonotonicAndCoverTheRange() {
        val stops = logStops(50.0, 75_000.0)
        assertEquals(50.0, stops.first(), 0.0)
        assertEquals(75_000.0, stops.last(), 0.0)
        assertTrue(500.0 in stops)
        val sizes = binaryStops(64.0, 65_536.0)
        assertEquals(listOf(512.0, 768.0, 1024.0, 1536.0), sizes.filter { it in 500.0..1600.0 })
        assertEquals(65_536.0, sizes.last(), 0.0)
        assertEquals(stops.sorted(), stops)
        assertEquals(listOf(0.0, 0.05, 0.1), linearStops(0.0, 0.1, 0.05))
    }

    @Test fun unitsAreValidatedPersistedAndRequestTheTotalForPercent() {
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(displayUnits = mapOf(PanelMetric.BatteryLevel to DisplayUnit.GiB))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(displayUnits = mapOf(PanelMetric.MemoryTotal to DisplayUnit.Percent))
        }
        val style = PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable, PanelMetric.NetworkRx),
            displayUnits = mapOf(PanelMetric.MemoryAvailable to DisplayUnit.Percent, PanelMetric.NetworkRx to DisplayUnit.MiBPerSecond))
        assertTrue(PanelMetric.MemoryTotal in style.requestedMetrics)
        assertTrue(PanelMetric.MemoryTotal in style.samplingIntervals(SamplingSettings()))
        assertFalse(PanelMetric.MemoryTotal in style.copy(displayUnits = emptyMap()).requestedMetrics)
        val profile = PanelProfile("one", "One", content = ProfileContent(style.copy(chartMillis = 5_000)))
        val decoded = ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(ProfileCollection("one", listOf(profile))))
        assertEquals(style.displayUnits, decoded.active.content.appearance.displayUnits)
        assertEquals(5_000L, decoded.active.content.appearance.chartMillis)
    }
}
