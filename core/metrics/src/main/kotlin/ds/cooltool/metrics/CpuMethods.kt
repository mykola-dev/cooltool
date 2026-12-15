package ds.cooltool.metrics

enum class CpuMethod(
    override val id: String, override val title: String, val prefix: String, override val scope: String, val minimumMillis: Long,
    val unit: MetricUnit = MetricUnit.Percent, val estimated: Boolean = false,
    val recommendedMillis: Long = 1_000,
    /** Read through the Shell Link helper: ordinary apps are denied the source since Android 8. */
    val shellLink: Boolean = false,
) : MeasurementMethod {
    KernelTime("kernel_time", "Kernel CPU time", "C",
        "System busy %, excluding idle and iowait; interval CPU time from /proc/stat through Shell Link", 250,
        shellLink = true),
    IdleEstimate("idle_estimate", "Idle-time estimate", "CI",
        "Estimated non-idle residency %, all online CPUs; at least 10 s (10.1 s acquisition floor includes read-skew margin). Includes non-idle iowait differences", 10_100,
        estimated = true, recommendedMillis = 10_100),
    SchedulerEstimate("scheduler_estimate", "Scheduler activity estimate (WALT)", "CW",
        "Estimated scheduler activity %, mean across online CPUs; capacity-scaled previous WALT window, not elapsed busy time", 1_000, estimated = true),
    LoadAverage("load_average", "System load, 1 minute", "CL",
        "1-minute exponentially smoothed runnable and uninterruptible task count, device-wide; not CPU busy %. Slow onset and recovery",
        5_000, MetricUnit.Tasks, estimated = true, recommendedMillis = 15_000),
}

fun metricUnit(metric: PanelMetric, sample: MetricSample): MetricUnit =
    MetricCatalog[metric].unit

/** CPU presentation is a bounded percent index; native measurements remain available separately. */
fun normalizeCpuSample(sample: MetricSample, method: CpuMethod): MetricSample {
    val raw = (sample.value as? MetricValue.Number)?.value
    val tagged = sample.copy(cpuMethod = method, cpuRawValue = raw?.takeIf { it.isFinite() && it >= 0 })
    // Never let a native task value escape as a stale percent. The engine
    // may restore only a previous normalized value with the same method/policy.
    if (sample.state != SampleState.Ready) return tagged.copy(value = null)
    if (raw == null || !raw.isFinite() || raw < 0) {
        return tagged.copy(state = SampleState.Unavailable, value = null, sampledAtMillis = null, reason = "Invalid CPU source value", brief = Brief.BadData)
    }
    val reference = if (method.unit == MetricUnit.Percent) 100.0 else sample.cpuReference
    if (reference == null || !reference.isFinite() || reference <= 0) {
        return tagged.copy(state = SampleState.Unavailable, value = null, sampledAtMillis = null,
            reason = "Cannot normalize system load: a nonempty online CPU set is required", brief = Brief.BadData)
    }
    val percent = if (method.unit == MetricUnit.Percent) raw else raw / reference * 100.0
    if (!percent.isFinite() || method.unit == MetricUnit.Percent && raw > 100.0) {
        return tagged.copy(state = SampleState.Unavailable, value = null, sampledAtMillis = null, reason = "Invalid CPU percent interval", brief = Brief.BadData)
    }
    val formula = when (method) {
        CpuMethod.LoadAverage -> "1-minute load / online CPU count × 100; normalized activity index, not busy-time accounting"
        else -> null
    }
    return tagged.copy(value = MetricValue.Number(percent.coerceIn(0.0, 100.0)), cpuReference = reference,
        reason = listOfNotNull(sample.reason, formula,
            if (percent > 100) "Display saturated at 100%; raw measurement is retained" else null).joinToString(". ").ifEmpty { null })
}

/**
 * A user-chosen 100% reference for a native-unit method (System load: tasks). Null keeps the
 * method's own reference (the online CPU count). The raw value is untouched.
 */
fun MetricSample.withCpuMaximum(maximum: Double?): MetricSample {
    val raw = cpuRawValue
    if (maximum == null || maximum <= 0 || !maximum.isFinite() || !state.hasReading || raw == null ||
        cpuMethod?.unit == MetricUnit.Percent) return this
    return copy(value = MetricValue.Number((raw / maximum * 100.0).coerceIn(0.0, 100.0)), cpuReference = maximum)
}

/** Strict Toybox/C-locale output. Never reinterpret task counts as a utilization percentage. */
fun decodeToyboxUptime(text: String, at: Long): MetricSample {
    val tail = Regex("""load averages?:[ \t]*([0-9]+(?:\.[0-9]+)?)[ \t]*,[ \t]*([0-9]+(?:\.[0-9]+)?)[ \t]*,[ \t]*([0-9]+(?:\.[0-9]+)?)[ \t\r\n]*$""")
    val match = text.takeIf { it.length <= 4096 }?.let { tail.find(it) }
        ?: return MetricSample.unavailable("Unrecognized Toybox uptime load-average output", Brief.BadData)
    val values = match.groupValues.drop(1).map { it.toDoubleOrNull() }
    if (values.any { it == null || !it.isFinite() || it < 0 }) {
        return MetricSample.unavailable("Invalid system load averages", Brief.BadData)
    }
    return MetricSample.number(values.first()!!, at)
        .copy(reason = "1-minute system load in runnable/uninterruptible tasks, not CPU busy %; slowly decaying kernel average")
}

/** Linux cpulist format; reject malformed, overlapping or unbounded lists. */
fun decodeCpuList(text: String): Set<Int>? = try {
    val result = mutableSetOf<Int>()
    text.trim().split(',').forEach { part ->
        val limits = part.split('-').map { it.toInt() }
        require(limits.size in 1..2)
        val first = limits.first()
        val last = limits.last()
        require(first in 0..255 && last in first..255)
        (first..last).forEach { require(result.add(it)) }
    }
    result.takeIf { it.isNotEmpty() }
} catch (_: IllegalArgumentException) { null }

/** Accept a complete, consistent online snapshot only. Never average a partial cluster. */
fun decodeWalt(text: String, online: Set<Int>, at: Long): MetricSample {
    fun invalid() = MetricSample.unavailable("Incomplete or malformed WALT CPU activity snapshot", Brief.BadData)
    val headers = Regex("(?m)^CPU([0-9]+)\\s*$").findAll(text).toList()
    if (headers.isEmpty() || online.isEmpty()) return invalid()
    val seen = mutableSetOf<Int>()
    val values = mutableListOf<Int>()
    headers.forEachIndexed { index, header ->
        val cpu = header.groupValues[1].toIntOrNull() ?: return invalid()
        if (!seen.add(cpu)) return invalid()
        val block = text.substring(header.range.last + 1, headers.getOrNull(index + 1)?.range?.first ?: text.length)
        fun field(name: String): Int? {
            val matches = Regex("(?m)^\\s*${Regex.escape(name)}:\\s*([0-9]+)\\s*$").findAll(block).toList()
            return matches.singleOrNull()?.groupValues?.get(1)?.toIntOrNull()
        }
        val reportedOnline = field("Online") ?: return invalid()
        if (reportedOnline !in 0..1 || (reportedOnline == 1) != (cpu in online)) return invalid()
        if (cpu in online) {
            if (field("CPU") != cpu) return invalid()
            val busy = field("Busy%")?.takeIf { it in 0..100 } ?: return invalid()
            values += busy
        }
    }
    if (!seen.containsAll(online) || values.size != online.size) return invalid()
    return MetricSample.number(values.average(), at).copy(
        reason = "Estimated scheduler activity; capacity-scaled previous WALT window; not busy-time accounting",
    )
}

data class CpuIdleSnapshot(
    val times: Map<Int, Map<String, Long>>,
    val awakeMillis: Long,
    val elapsedMillis: Long,
)

/** Invalid intervals rebaseline, never clamp an impossible percentage into a plausible one. */
class CpuIdleRate {
    private var previous: CpuIdleSnapshot? = null
    fun sample(frame: CpuIdleSnapshot?, at: Long): MetricSample {
        val old = previous
        previous = frame
        if (frame == null || frame.times.isEmpty() ||
            frame.times.values.any { it.isEmpty() || it.values.any { value -> value < 0 } }) {
            previous = null
            return MetricSample.unavailable("Incomplete CPU idle-state counters", Brief.BadData)
        }
        if (old == null) return MetricSample.waiting("Collecting idle-time baseline; at least 10 s")
        val awake = frame.awakeMillis - old.awakeMillis
        val elapsed = frame.elapsedMillis - old.elapsedMillis
        if (awake < 10_000) return MetricSample.waiting("Idle interval shorter than 10 s; collecting new baseline")
        // Sequential millisecond clock reads can differ by a tick in either direction.
        if (elapsed - awake !in -10L..100L) return MetricSample.waiting("Suspend or clock discontinuity; collecting new idle baseline")
        if (elapsed > 3_660_000) return MetricSample.waiting("Long idle sampling gap; collecting new baseline")
        if (frame.times.keys != old.times.keys) return MetricSample.waiting("Online CPUs changed; collecting new idle baseline")
        var idle = 0.0
        frame.times.forEach { (cpu, states) ->
            val before = old.times.getValue(cpu)
            if (states.keys != before.keys) return MetricSample.waiting("CPU idle states changed; collecting new baseline")
            var cpuIdle = 0.0
            states.forEach { (state, value) ->
                val prior = before.getValue(state)
                if (value < prior) return MetricSample.waiting("CPU idle counter reset; collecting new baseline")
                cpuIdle += (value - prior).toDouble()
            }
            if (cpuIdle !in 0.0..(awake * 1000.0)) {
                return MetricSample.waiting("Invalid idle accounting interval; collecting new baseline")
            }
            idle += cpuIdle
        }
        return MetricSample.number(100.0 * (1.0 - idle / (awake * 1000.0 * frame.times.size)), at)
            .copy(reason = "Estimated non-idle residency over ${elapsed / 1000.0} s; not /proc/stat busy accounting")
    }
}
