package ds.cooltool.engine

import ds.cooltool.metrics.*

/** One in-memory value per sensor, used only by editor previews; owns no coroutine or source. */
internal class PreviewReadings {
    private data class Key(val sampling: SamplingSettings, val amount: AmountShown,
        val cpuRanges: Map<CpuMethod, PlotRange>, val definition: CustomReadIdentity?)
    private data class Entry(val key: Key, val sample: MetricSample)
    private val entries = mutableMapOf<PanelMetric, Entry>()

    private fun key(metric: PanelMetric, style: PanelAppearance, sampling: SamplingSettings) = Key(
        sampling, style.amountShown(metric), style.cpuRanges,
        style.registry.readIdentity(metric),
    )

    @Synchronized fun record(snapshot: PanelSnapshot, style: PanelAppearance, sampling: SamplingSettings) {
        entries.keys.removeAll { it !in style.registry || it in style.disabledMetrics }
        snapshot.readings.forEach { (metric, sample) ->
            if (metric in style.registry && metric !in style.disabledMetrics &&
                sample.state.hasReading && sample.value != null) {
                entries[metric] = Entry(key(metric, style, sampling), sample.copy(state = SampleState.Stale))
            }
        }
    }

    @Synchronized fun merge(snapshot: PanelSnapshot, style: PanelAppearance, sampling: SamplingSettings): PanelSnapshot {
        val cached = entries.filter { (metric, entry) ->
            metric in style.registry && metric !in style.disabledMetrics && entry.key == key(metric, style, sampling) &&
                (snapshot.readings[metric]?.state ?: SampleState.Waiting) == SampleState.Waiting
        }.mapValues { it.value.sample }
        return snapshot.copy(readings = cached + snapshot.readings.filter { (metric, sample) ->
            metric !in style.disabledMetrics && (metric !in cached || sample.state != SampleState.Waiting)
        })
    }
}
