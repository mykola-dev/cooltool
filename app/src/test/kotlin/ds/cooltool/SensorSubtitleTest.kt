package ds.cooltool

import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.SampleState
import org.junit.Assert.*
import org.junit.Test

class SensorSubtitleTest {
    @Test fun theTopBarNotesStaleOnlyForALateReadingOfASensorThatIsOn() {
        val late = MetricSample.number(5.0, 0).copy(state = SampleState.Stale)
        assertTrue(showsStale(late))
        assertFalse(showsStale(late, on = false))
        assertFalse(showsStale(MetricSample.number(5.0, 0)))
        // No value is its own state; a late read without one is never "Stale".
        assertFalse(showsStale(MetricSample(SampleState.Stale)))
        assertFalse(showsStale(MetricSample.unavailable("Gone", Brief.NoData)))
        assertFalse(showsStale(MetricSample()))
        // A late value is not an error: it has no failure brief.
        assertNull(failureBrief(late))
    }

    @Test fun theTopBarSaysTheBriefOfAFailureElseTheState() {
        assertEquals(Brief.Timeout, failureBrief(MetricSample.unavailable("Custom source did not answer in time", Brief.Timeout)))
        assertEquals(Brief.NoNetwork, failureBrief(MetricSample.unavailable("No network connection", Brief.NoNetwork)))
        assertEquals(Brief.Permission, failureBrief(MetricSample.permission("Denied")))
        assertNull(failureBrief(MetricSample()))
        assertEquals(R.string.state_waiting, sampleStateRes(SampleState.Waiting))
        assertEquals(R.string.state_no_value, sampleStateRes(SampleState.Stale))
        assertEquals(R.string.value_unavailable, sampleStateRes(SampleState.Unavailable))
    }
}
