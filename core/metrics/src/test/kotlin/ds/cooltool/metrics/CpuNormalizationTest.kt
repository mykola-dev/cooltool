package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CpuNormalizationTest {
    @Test fun everyMethodProducesPercentAndRetainsItsNativeValue() {
        fun normalized(raw: Double, reference: Double?, method: CpuMethod) =
            normalizeCpuSample(MetricSample.number(raw, 17).copy(cpuReference = reference), method)
        CpuMethod.entries.filter { it.unit == MetricUnit.Percent }.forEach { method ->
            val sample = normalized(25.0, null, method)
            assertEquals(MetricValue.Number(25.0), sample.value)
            assertEquals(25.0, sample.cpuRawValue!!, 0.0)
            assertEquals(100.0, sample.cpuReference!!, 0.0)
        }
        val load = normalized(4.0, 8.0, CpuMethod.LoadAverage)
        assertEquals(17L, load.sampledAtMillis)
        assertEquals(4.0, load.cpuRawValue!!, 0.0)
        assertEquals(MetricValue.Number(50.0), load.value)
        assertEquals(MetricUnit.Percent, metricUnit(PanelMetric.CpuSystem, load))
        assertEquals(50.0, load.plotValue()!!, 0.0)
        assertEquals(MetricValue.Number(0.0), normalized(0.0, 8.0, CpuMethod.LoadAverage).value)
    }

    @Test fun aLateReadingFollowsTheChosenMaximumLikeAReadyOne() {
        val ready = normalizeCpuSample(MetricSample.number(4.0, 1).copy(cpuReference = 8.0), CpuMethod.LoadAverage)
        val stale = ready.copy(state = SampleState.Stale)
        assertEquals(ready.withCpuMaximum(16.0).value, stale.withCpuMaximum(16.0).value)
        assertEquals(MetricValue.Number(25.0), stale.withCpuMaximum(16.0).value)
    }

    @Test fun overloadSaturatesOnlyTheIndexAndNeverDestroysTheRawReading() {
        val load = normalizeCpuSample(MetricSample.number(20.0, 1).copy(cpuReference = 8.0), CpuMethod.LoadAverage)
        assertEquals(MetricValue.Number(100.0), load.value)
        assertEquals(20.0, load.cpuRawValue!!, 0.0)
        assertTrue(load.reason!!.contains("saturated"))
    }

    @Test fun missingOrInvalidReferenceCannotBecomeAZeroOrAFullBar() {
        listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { reference ->
            listOf(CpuMethod.LoadAverage).forEach { method ->
                val sample = normalizeCpuSample(MetricSample.number(100.0, 1).copy(cpuReference = reference), method)
                assertEquals(SampleState.Unavailable, sample.state)
                assertNull(sample.value)
                assertNull(sample.sampledAtMillis)
                assertEquals(100.0, sample.cpuRawValue!!, 0.0)
            }
        }
        assertEquals(SampleState.Unavailable, normalizeCpuSample(MetricSample.number(101.0, 0), CpuMethod.KernelTime).state)
        assertEquals(SampleState.Waiting, normalizeCpuSample(MetricSample.waiting("Baseline"), CpuMethod.LoadAverage).state)
        assertNull(normalizeCpuSample(MetricSample(SampleState.Stale, MetricValue.Number(4.0),
            cpuReference = 8.0), CpuMethod.LoadAverage).value)
        assertEquals(SampleState.Unavailable, normalizeCpuSample(MetricSample.number(-1.0, 0).copy(cpuReference = 8.0), CpuMethod.LoadAverage).state)
    }

    @Test fun rawPreferenceRoundTrips() {
        val profile = PanelProfile("one", "Everyday", content = ProfileContent(sampling = SamplingSettings(cpuShowRaw = true)))
        assertTrue(ProfileCodec.decode(ProfileCodec.export(profile)).content.sampling.cpuShowRaw)
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }
}
