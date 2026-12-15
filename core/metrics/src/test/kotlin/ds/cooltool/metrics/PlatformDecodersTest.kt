package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PlatformDecodersTest {
    @Test fun currentKeepsSignPrecisionAndZeroButNotUnsupportedSentinel() {
        assertEquals(MetricValue.Number(-125.5), decodeBatteryCurrent(-125500, 0).value)
        assertEquals(MetricValue.Number(0.0), decodeBatteryCurrent(0, 0).value)
        assertEquals(SampleState.Unavailable, decodeBatteryCurrent(Int.MIN_VALUE, 0).state)
        assertEquals(SampleState.Unavailable, decodeBatteryCurrent(null, 0).state)
    }
    @Test fun frequencyDoesNotInventOfflineZero() {
        assertEquals(MetricValue.Number(1804.8), decodeFrequency(1804800, 0).value)
        listOf(null, 0L, -1L).forEach { assertEquals(SampleState.Unavailable, decodeFrequency(it, 0).state) }
    }
    @Test fun radioScopesAndMissingSignalsAreNotValidZeros() {
        assertEquals(MetricValue.Number(-67.0), decodeWifiSignal(1, -67, 0).value)
        listOf(decodeWifiSignal(0, -67, 0), decodeWifiSignal(2, -67, 0), decodeWifiSignal(1, -127, 0),
            decodeWifiSignal(1, 0, 0), decodeWifiSignal(1, null, 0)).forEach { assertEquals(SampleState.Unavailable, it.state) }
        assertEquals(MetricValue.Number(0.0), decodeCellSignal(true, 0, 0).value)
        assertEquals(SampleState.Unavailable, decodeCellSignal(false, 0, 0).state)
        assertEquals(SampleState.Unavailable, decodeCellSignal(true, 5, 0).state)
    }
    @Test fun ambientIsIndependentAndReportsUnreliableSamples() {
        assertEquals(MetricValue.Number(0.0), decodeAmbientTemperature(0.0, true, 0).value)
        assertEquals(MetricValue.Number(-5.0), decodeAmbientTemperature(-5.0, true, 0).value)
        assertEquals(SampleState.Unavailable, decodeAmbientTemperature(20.0, false, 0).state)
        assertEquals(SampleState.Unavailable, decodeAmbientTemperature(Double.NaN, true, 0).state)
        assertEquals(SampleState.Unavailable, decodeAmbientTemperature(null, true, 0).state)
    }
    @Test fun capacityValidatesVolumeAndAllowsGenuinelyFullDisk() {
        assertEquals(MetricValue.Number(0.0), decodeStorage(0, 1048576, 0)[PanelMetric.StorageAvailable]?.value)
        assertEquals(MetricValue.Number(1.0), decodeStorage(0, 1048576, 0)[PanelMetric.StorageTotal]?.value)
        listOf(0L to 0L, -1L to 100L, 101L to 100L).forEach { (available, total) ->
            assertTrue(decodeStorage(available, total, 0).values.all { it.state == SampleState.Unavailable })
        }
    }
}
