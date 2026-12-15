package ds.cooltool

import androidx.compose.runtime.mutableStateOf
import ds.cooltool.access.Access
import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class SensorControlInputsTest {
    @Test fun changingValueAndAgeLeavesFormAloneButCapacityChangesBothRanges() {
        val reading = mutableStateOf(MetricSample.number(10.0, 1).copy(capacity = 100.0))
        val controls = reading.controlInputs(PanelMetric.MemoryAvailable, PanelAppearance())
        val first = controls.value
        assertEquals(PlotRange(0.0, 100.0), first.alertRange)
        reading.value = MetricSample.number(20.0, 2).copy(capacity = 100.0)
        assertSame(first, controls.value)
        reading.value = reading.value.copy(capacity = 200.0)
        assertEquals(PlotRange(0.0, 200.0), controls.value.autoRange)
        assertEquals(controls.value.autoRange, controls.value.alertRange)
        reading.value = MetricSample()
        assertNull(controls.value.autoRange)
    }

    @Test fun methodChangesAndPermissionFailuresReachTheForm() {
        val reading = mutableStateOf(MetricSample())
        val controls = reading.controlInputs(PanelMetric.CpuSystem, PanelAppearance())
        assertNull(controls.value.method)
        reading.value = MetricSample.missing(Access.ShellLink, "Unavailable").copy(cpuMethod = CpuMethod.LoadAverage)
        assertEquals(Access.ShellLink, controls.value.missingAccess)
        assertEquals(CpuMethod.LoadAverage, controls.value.method)
        reading.value = MetricSample.number(23.0, 2).copy(cpuMethod = CpuMethod.KernelTime)
        assertNull(controls.value.missingAccess)
        assertEquals(CpuMethod.KernelTime, controls.value.method)
    }
}
