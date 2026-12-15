package ds.cooltool.metrics

/** Per-subscription reducer. Invalid samples reset only this direction's baseline. */
class CounterRate {
    private var previous: Pair<Long, Long>? = null
    fun sample(counter: Long, at: Long, maxGapMillis: Long): MetricSample {
        if (counter < 0) {
            previous = null
            return MetricSample.unavailable("Counter unsupported", Brief.Unsupported)
        }
        val old = previous
        previous = counter to at
        if (old == null) return MetricSample.waiting("Collecting counter baseline")
        val elapsed = at - old.second
        if (counter < old.first || elapsed <= 0 || elapsed > maxGapMillis) {
            return MetricSample.waiting("Counter reset, elapsed gap or clock discontinuity")
        }
        return MetricSample.number((counter - old.first).toDouble() * 1000 / elapsed / 1024, at)
    }
    fun reset() { previous = null }
}

data class CpuTicks(val counters: List<Long>) {
    val total: Long get() = counters.fold(0L, Math::addExact)
    val idle: Long get() = Math.addExact(counters[3], counters[4])
}

fun decodeProcStat(line: String): CpuTicks? = try {
    val fields = line.trim().split(Regex("\\s+"))
    if (fields.firstOrNull() != "cpu" || fields.size < 9) null else {
        val values = fields.drop(1).take(8).map(String::toLong)
        if (values.any { it < 0 }) null else CpuTicks(values).also { it.total; it.idle }
    }
} catch (_: IllegalArgumentException) {
    null
} catch (_: ArithmeticException) {
    null
}

class SystemCpuRate {
    private var previous: CpuTicks? = null
    fun sample(frame: CpuTicks?, at: Long): MetricSample {
        val old = previous
        previous = frame
        if (frame == null) return MetricSample.unavailable("Malformed aggregate /proc/stat", Brief.BadData)
        if (old == null) return MetricSample.waiting("Collecting CPU baseline")
        if (frame.counters.zip(old.counters).any { (now, before) -> now < before }) {
            return MetricSample.waiting("CPU counters reset")
        }
        val total = frame.total - old.total
        val idle = frame.idle - old.idle
        if (total <= 0 || idle !in 0..total) return MetricSample.waiting("No valid CPU delta")
        return MetricSample.number((total - idle) * 100.0 / total, at)
    }
}

/** This process's CPU time as a share of all [cores]: 100% means every online core fully busy. */
class ProcessCpuRate {
    private var previous: Pair<Long, Long>? = null
    fun sample(cpuMillis: Long, awakeMillis: Long, at: Long, cores: Int = 1): MetricSample {
        val old = previous
        previous = if (cpuMillis >= 0 && awakeMillis >= 0) cpuMillis to awakeMillis else null
        if (previous == null) return MetricSample.unavailable("Invalid process CPU counter", Brief.BadData)
        if (old == null || cpuMillis < old.first || awakeMillis <= old.second) {
            return MetricSample.waiting("Collecting process CPU baseline")
        }
        val share = (cpuMillis - old.first) * 100.0 / (awakeMillis - old.second) / cores.coerceAtLeast(1)
        return MetricSample.number(share.coerceAtMost(100.0), at)
    }
}

fun decodeGnss(used: Int, visible: Int, at: Long): MetricSample =
    if (visible < 0 || used !in 0..visible) MetricSample.unavailable("Malformed satellite counts", Brief.BadData)
    else MetricSample(SampleState.Ready, MetricValue.Satellites(used, visible), sampledAtMillis = at)
