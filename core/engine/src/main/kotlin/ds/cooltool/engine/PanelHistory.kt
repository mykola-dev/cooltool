package ds.cooltool.engine

import ds.cooltool.metrics.*

/**
 * Process-shared, in-memory only. The chart redraws on its own cadence: each new [tick] adds one
 * slot holding the current reading (a gap when it is not ready), whether or not the sensor has
 * produced a new sample since. Sampling cadences are unaffected. Readings are never persisted.
 */
internal class PanelHistory {
    private var metric: PanelMetric? = null
    private var lastSample: MetricSample? = null
    private var lastTick: Long? = null
    private val points = ArrayDeque<ChartPoint>()
    private var published = emptyList<ChartPoint>()

    private fun clearPoints() {
        points.clear()
        published = emptyList()
    }

    fun update(selected: PanelMetric?, readings: Map<PanelMetric, MetricSample>, now: Long, tick: Long = now): List<ChartPoint> {
        if (selected != metric) {
            metric = selected
            clearPoints()
            lastSample = null
        }
        if (selected == null) return emptyList()
        val sample = readings[selected] ?: MetricSample()
        if (sample.cpuMethod != lastSample?.cpuMethod || sample.cpuPolicy != lastSample?.cpuPolicy ||
             sample.cpuReference != lastSample?.cpuReference || sample.memoryMethod != lastSample?.memoryMethod ||
             sample.customDefinition != lastSample?.customDefinition) {
            clearPoints()
            lastTick = null
        }
        lastSample = sample
        if (sample.state == SampleState.PermissionRequired) {
            clearPoints()
            return emptyList()
        }
        if (tick != lastTick) {
            lastTick = tick
            if (points.lastOrNull()?.atMillis?.let { now < it } == true) points.clear()
            if (points.lastOrNull()?.atMillis == now) points.removeLast()
            points.addLast(ChartPoint(now, sample.plotValue()))
        } else {
            // Between ticks the newest slot follows the current reading; older slots are fixed.
            val newest = points.lastOrNull() ?: return published
            val value = sample.plotValue()
            if (newest.value?.toBits() == value?.toBits()) return published
            points[points.lastIndex] = newest.copy(value = value)
        }
        // Slots must survive long enough to reach the chart's left edge even at slow
        // cadences. Time expiry would erase still-visible bars.
        while (points.size > MAX_CHART_HISTORY_SAMPLES) points.removeFirst()
        published = points.toList()
        return published
    }
}
