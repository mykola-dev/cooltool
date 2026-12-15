package ds.cooltool

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import ds.cooltool.metrics.*

// Keep one demand subscription. Each composition observes just its own sample.
internal fun State<PanelSnapshot>.catalogReading(metric: PanelMetric): State<MetricSample?> =
    derivedStateOf(structuralEqualityPolicy()) { value.readings[metric] }

internal fun PanelSnapshot.hasWaitingRow(eligible: List<PanelMetric>): Boolean =
    eligible.any { (readings[it]?.state ?: SampleState.Waiting) == SampleState.Waiting }
