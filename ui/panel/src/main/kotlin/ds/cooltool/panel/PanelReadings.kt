package ds.cooltool.panel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import ds.cooltool.metrics.*

/** Read only at the rendering site. The window and editor retain a single snapshot subscription. */
internal fun <T> State<PanelSnapshot>.selectPanelValue(select: (PanelSnapshot) -> T): State<T> =
    derivedStateOf(structuralEqualityPolicy()) { select(value) }

internal fun State<PanelSnapshot>.withDisabledRows(disabled: Set<PanelMetric>): State<PanelSnapshot> {
    if (disabled.isEmpty()) return this
    val slots = disabled.associateWith { MetricSample.unavailable("Sensor is disabled", Brief.Disabled) }
    return selectPanelValue { it.copy(readings = it.readings + slots) }
}

private val waiting = MetricSample()

internal fun State<PanelSnapshot>.sampleFor(metric: PanelMetric) =
    selectPanelValue { it.readings[metric] ?: waiting }

@Composable
fun State<PanelSnapshot>.panelReading(metric: PanelMetric): MetricSample =
    remember(this, metric) { sampleFor(metric) }.value

// RAM and storage may change scale when another metric publishes its measured total.
internal fun State<PanelSnapshot>.rangeFor(metric: PanelMetric, appearance: PanelAppearance) =
    selectPanelValue { plotRange(metric, it.readings, appearance, it.cpuMethod) }

internal fun State<PanelSnapshot>.historyFor(metric: PanelMetric) =
    selectPanelValue { if (it.chartMetric == metric) it.history else emptyList() }

internal fun State<PanelSnapshot>.methodFor(metric: PanelMetric) =
    selectPanelValue { it.readings[metric]?.cpuMethod }
