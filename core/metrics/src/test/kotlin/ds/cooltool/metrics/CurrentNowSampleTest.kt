package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CurrentNowSampleTest {
    @Test fun preservesSignPrecisionSmallReadingsAndRealZero() {
        listOf(-125500L to -125.5, 0L to 0.0, 250001L to 250.001, 500L to 0.5).forEach { (raw, ma) ->
            val sample = currentNowSample(raw, 123)
            assertEquals(SampleState.Ready, sample.state)
            assertEquals(MetricValue.Number(ma), sample.value)
            assertEquals(123L, sample.sampledAtMillis)
            assertTrue(sample.reason!!.contains("Android CURRENT_NOW"))
        }
    }

    @Test fun missingAndUnsupportedApiValuesNeverBecomeAReading() {
        listOf(null, Long.MIN_VALUE, Long.MAX_VALUE, Int.MIN_VALUE.toLong()).forEach { raw ->
            val sample = currentNowSample(raw, 123)
            assertEquals(SampleState.Unavailable, sample.state)
            assertNull(sample.value)
            assertNull(sample.sampledAtMillis)
        }
    }
}
