package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CpuMethodsTest {
    @Test fun toyboxLoadParsesOnlyTheNamedThreeValueTailAndKeepsTaskUnits() {
        val sample = decodeToyboxUptime(" 12:23:45 up 2 days, 03:04,  load average: 123.45, 2.00, 0.00\n", 9)
        assertEquals(MetricValue.Number(123.45), sample.value)
        assertEquals(9L, sample.sampledAtMillis)
        assertEquals(MetricValue.Number(0.0), decodeToyboxUptime("up 1 min, load averages: 0, 0, 0", 1).value)
        listOf(
            "", "up 123.4 seconds", "load average: 1, 2", "load average: 1, 2, 3, 4",
            "load average: -1, 2, 3", "load average: NaN, 2, 3", "load average: 1, 2, Infinity",
            "load average: 1,2,3 garbage", "load average: 1.2.3, 2, 3",
            "load average: " + "9".repeat(400) + ", 2, 3",
            " ".repeat(4097) + "load average: 1, 2, 3",
        ).forEach { assertEquals(it.take(80), SampleState.Unavailable, decodeToyboxUptime(it, 0).state) }
        assertEquals(MetricUnit.Percent, metricUnit(PanelMetric.CpuSystem, sample.copy(cpuMethod = CpuMethod.LoadAverage)))
        assertEquals(5_000L, SamplingSettings(cpuMethod = CpuMethod.LoadAverage).effectiveMillis(PanelMetric.CpuSystem))
        assertEquals(5_000L, SamplingSettings(cpuMethod = CpuMethod.LoadAverage,
            overrides = mapOf(PanelMetric.CpuSystem to RefreshRate.Custom(250))).effectiveMillis(PanelMetric.CpuSystem))
    }

    @Test fun cpuAlwaysUsesZeroToHundredAndRetainsOldRangesAsInertProfileData() {
        val metric = PanelMetric.CpuSystem
        val custom = PanelAppearance(ranges = mapOf(metric to PlotRange(20.0, 80.0)),
            cpuRanges = mapOf(CpuMethod.LoadAverage to PlotRange(0.0, 24.0)))
        CpuMethod.entries.forEach { method ->
            assertEquals(PlotRange(0.0, 100.0), plotRange(metric, emptyMap(), custom, method))
            assertNull(customPlotRange(metric, custom, method))
        }
        assertEquals(custom, custom.withPlotRange(metric, CpuMethod.LoadAverage, PlotRange(0.0, 24.0)))
        val profile = PanelProfile("one", "Everyday", content = ProfileContent(appearance = custom,
            sampling = SamplingSettings(cpuMethod = CpuMethod.LoadAverage, cpuPolicy = "policy4", cpuShowRaw = true)))
        assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
        val local = ProfileCollection(profile.id, listOf(profile))
        assertEquals(local, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(local)))
    }

    private fun block(cpu: Int, busy: String = "25", online: Int = 1) =
        "CPU$cpu\n\tCPU: $cpu\n\tOnline: $online\n\tBusy%: $busy\n"

    @Test fun cpuListsRejectMalformedOverlappingAndExcessiveRanges() {
        assertEquals(setOf(0, 1, 2, 4), decodeCpuList("0-2,4\n"))
        listOf("", "0-2,2", "-1", "2-1", "0-99999", "0,", "0-1-2", "x").forEach {
            assertNull(it, decodeCpuList(it))
        }
    }

    @Test fun waltRequiresEveryOnlineCpuAndValidUniqueFields() {
        val valid = block(0, "0") + block(1, "100")
        assertEquals(MetricValue.Number(50.0), decodeWalt(valid, setOf(0, 1), 7).value)
        listOf(
            block(0), valid + block(0), block(0, "101") + block(1),
            block(0, "-1") + block(1), block(0, "nan") + block(1),
            block(0, online = 0) + block(1),
            valid.replace("CPU: 1", "CPU: 2"),
            valid.replace("Busy%: 100", "Busy%: 100\nBusy%: 0"),
        ).forEach { assertEquals(SampleState.Unavailable, decodeWalt(it, setOf(0, 1), 1).state) }
        assertEquals(SampleState.Unavailable, decodeWalt(valid, emptySet(), 1).state)
    }

    private fun snapshot(time: Long, idle: Long, online: Set<Int> = setOf(0, 1), sleep: Long = 0) =
        CpuIdleSnapshot(online.associateWith { mapOf("state0" to idle, "state1" to 0L) }, time, time + sleep)

    @Test fun idleUsesACompleteTenSecondWindowAndPreservesRealZero() {
        val rate = CpuIdleRate()
        assertEquals(SampleState.Waiting, rate.sample(snapshot(0, 0), 0).state)
        assertEquals(MetricValue.Number(50.0), rate.sample(snapshot(10_000, 5_000_000), 10_000).value)
        assertEquals(MetricValue.Number(0.0), rate.sample(snapshot(20_000, 15_000_000), 20_000).value)
        assertEquals(MetricValue.Number(100.0), rate.sample(snapshot(30_000, 15_000_000), 30_000).value)
    }

    @Test fun invalidIdleIntervalsRebaselineWithoutClamping() {
        listOf(
            snapshot(1_000, 500_000), snapshot(10_000, 10_000_001),
            snapshot(10_000, 10, sleep = 500), snapshot(10_000, 1, online = setOf(0)),
            snapshot(3_700_000, 1),
            CpuIdleSnapshot(mapOf(0 to emptyMap()), 10_000, 10_000),
        ).forEach { invalid ->
            val rate = CpuIdleRate()
            rate.sample(snapshot(0, 0), 0)
            assertNull(rate.sample(invalid, 10_000).value)
        }
        val rate = CpuIdleRate()
        rate.sample(snapshot(0, 100), 0)
        assertNull(rate.sample(snapshot(10_000, 50), 10_000).value)
        assertEquals(MetricValue.Number(50.0), rate.sample(snapshot(20_000, 5_000_050), 20_000).value)
        assertEquals(SampleState.Unavailable, rate.sample(null, 30_000).state)
        assertEquals(SampleState.Waiting, rate.sample(snapshot(40_000, 6_000_000), 40_000).state)
    }

    @Test fun sequentialClockReadQuantizationDoesNotMasqueradeAsSuspend() {
        val rate = CpuIdleRate()
        rate.sample(snapshot(0, 0, sleep = 1), 0)
        assertEquals(SampleState.Ready, rate.sample(snapshot(10_100, 5_000_000), 10_100).state)
    }

    @Test fun methodCadenceAndProfileRoundTripRetainManualChoice() {
        CpuMethod.entries.forEach { method ->
            val settings = SamplingSettings(cpuMethod = method, overrides = mapOf(PanelMetric.CpuSystem to RefreshRate.Custom(250)))
            assertTrue(settings.effectiveMillis(PanelMetric.CpuSystem) >= method.minimumMillis)
            val profile = PanelProfile("one", "Everyday", content = ProfileContent(sampling = settings))
            assertEquals(method, ProfileCodec.decode(ProfileCodec.export(profile)).content.sampling.cpuMethod)
            val collection = ProfileCollection("one", listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        }
        val future = ProfileCodec.export(PanelProfile("one", "Everyday")).replace("\"kernel_time\"", "\"magic\"")
        assertThrows(RuntimeException::class.java) { ProfileCodec.decode(future) }
    }
}
