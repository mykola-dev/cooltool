package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CounterDecodersTest {
    @Test fun networkUsesActualElapsedTimeAndDistinguishesRealZero() {
        val rate = CounterRate()
        assertEquals(SampleState.Waiting, rate.sample(2048, 0, 10_000).state)
        assertEquals(MetricValue.Number(2.0), rate.sample(6144, 2000, 10_000).value)
        assertEquals(MetricValue.Number(0.0), rate.sample(6144, 4000, 10_000).value)
    }
    @Test fun unsupportedResetGapAndDuplicateTimestampWarmUpWithoutSpikes() {
        val rate = CounterRate()
        rate.sample(100, 0, 10_000)
        assertEquals(SampleState.Waiting, rate.sample(99, 1000, 10_000).state)
        assertEquals(SampleState.Waiting, rate.sample(100, 1000, 10_000).state)
        assertEquals(SampleState.Waiting, rate.sample(1000, 20_000, 10_000).state)
        assertEquals(SampleState.Unavailable, rate.sample(-1, 21_000, 10_000).state)
        assertEquals(SampleState.Waiting, rate.sample(2000, 22_000, 10_000).state)
        rate.reset()
        assertEquals(SampleState.Waiting, rate.sample(3000, 23_000, 10_000).state)
    }
    @Test fun independentDirectionsDoNotPoisonEachOther() {
        val rx = CounterRate()
        val tx = CounterRate()
        rx.sample(0, 0, 10_000)
        tx.sample(-1, 0, 10_000)
        assertEquals(MetricValue.Number(1.0), rx.sample(1024, 1000, 10_000).value)
        assertEquals(SampleState.Waiting, tx.sample(100, 1000, 10_000).state)
    }
    @Test fun cpuIgnoresGuestColumnsAndExcludesIdleAndIowait() {
        val reducer = SystemCpuRate()
        val first = decodeProcStat("cpu 500 0 100 300 100 0 0 0 9999 9999")
        val next = decodeProcStat(" cpu   650 0 100 350 100 0 0 0 99999 99999 ")
        assertEquals(SampleState.Waiting, reducer.sample(first, 0).state)
        assertEquals(MetricValue.Number(75.0), reducer.sample(next, 1000).value)
    }
    @Test fun cpuRejectsMalformedOverflowAndCounterResets() {
        listOf("", "cpu0 1 2 3 4 5 6 7 8", "cpu 1 2", "cpu -1 2 3 4 5 6 7 8",
            "cpu 9223372036854775807 1 0 0 0 0 0 0").forEach { assertNull(decodeProcStat(it)) }
        val reducer = SystemCpuRate()
        reducer.sample(decodeProcStat("cpu 10 0 0 10 0 0 0 0"), 0)
        assertEquals(SampleState.Waiting, reducer.sample(decodeProcStat("cpu 1 0 0 1 0 0 0 0"), 1000).state)
        assertEquals(SampleState.Unavailable, reducer.sample(null, 2000).state)
    }
    @Test fun processCpuIsAShareOfAllOnlineCores() {
        val reducer = ProcessCpuRate()
        reducer.sample(100, 1000, 0, cores = 2)
        assertEquals(MetricValue.Number(75.0), reducer.sample(1600, 2000, 1000, cores = 2).value)
        assertEquals(SampleState.Waiting, reducer.sample(10, 3000, 2000).state)
    }
    @Test fun satellitesAndNonFiniteValuesAreTruthful() {
        assertEquals(MetricValue.Satellites(2, 4), decodeGnss(2, 4, 0).value)
        assertEquals(MetricValue.Satellites(0, 0), decodeGnss(0, 0, 0).value)
        assertEquals(SampleState.Unavailable, decodeGnss(5, 4, 0).state)
        assertEquals(SampleState.Unavailable, MetricSample.number(Double.NaN, 0).state)
        assertEquals(SampleState.Unavailable, MetricSample.number(Double.POSITIVE_INFINITY, 0).state)
    }
}
