package ds.cooltool

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ds.cooltool.metrics.PanelMetric

/** Keep the baseline screen unchanged; larger dynamic collections compose visible rows only. */
@Composable
internal fun MetricItems(metrics: List<PanelMetric>, row: @Composable (PanelMetric) -> Unit) {
    if (metrics.size <= PanelMetric.entries.size) metrics.forEach { row(it) }
    else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
        items(metrics, key = { it.storageKey }) { row(it) }
    }
}
