package ds.cooltool.metrics

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Immutable enabled readings. Sampling and acquisition never happen in the renderer. */
data class PanelSnapshot(
    val readings: Map<PanelMetric, MetricSample> = emptyMap(),
    /** History of each sensor with a chart lane. */
    val histories: Map<PanelMetric, List<ChartPoint>> = emptyMap(),
    val cpuMethod: CpuMethod = CpuMethod.KernelTime,
)

interface Monitor {
    /** Each collector holds demand for the same shared panel. */
    val panel: Flow<PanelSnapshot>
    /** Editor-only last-known readings. Holding cached values never acquires a source. */
    val preview: Flow<PanelSnapshot> get() = panel
    /** Visible sensor list: also acquire enabled sensors without panel placement. */
    val catalog: Flow<PanelSnapshot> get() = panel
    fun inspect(metric: PanelMetric): Flow<MetricSample> = panel.map { it.readings[metric] ?: MetricSample() }
    fun refreshCapabilities() = Unit
    /** Pause acquisition and history ticks without releasing presentation state. */
    fun setInteractive(interactive: Boolean) = Unit
}
