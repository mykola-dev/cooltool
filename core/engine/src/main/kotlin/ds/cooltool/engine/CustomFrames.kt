package ds.cooltool.engine

import ds.cooltool.access.Access
import ds.cooltool.metrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** The engine's safety net on top of each source's own limit, so the lower layer reports its own brief first. */
private const val TimeoutGraceMillis = 2_000L

/**
 * One coroutine per custom sensor (`docs/custom-sensors.md`), all under a [SupervisorJob] on
 * [dispatcher]: a slow or hanging sensor never delays another one. Each sensor ticks on its own
 * grid 0, T, 2T…, has at most one read in flight and skips a tick that comes while it still runs.
 * A late result is published at once; the next read waits for the next grid tick. While a read is
 * overdue the last value is published as [SampleState.Stale].
 * Changing a sensor's definition (or asking for a retry) restarts only that sensor's loop.
 */
internal fun customFrames(
    demand: Flow<List<CustomDemand>>, reader: CustomAcquisition?, clock: MonotonicClock,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): Flow<Map<PanelMetric, MetricSample>> = channelFlow {
    val samples = MutableStateFlow<Map<PanelMetric, MetricSample>>(emptyMap())
    val supervisor = SupervisorJob(coroutineContext.job)
    val scope = CoroutineScope(coroutineContext + supervisor + dispatcher)
    class Running(val key: Pair<CustomReadIdentity, Long>, val lane: SensorLane, val demand: MutableStateFlow<CustomDemand>, val job: Job)
    val running = mutableMapOf<PanelMetric, Running>()
    launch { samples.collect { send(it) } }
    try {
        demand.collect { work ->
            val ids = work.map { it.sensor.id }.toSet()
            running.keys.filter { it !in ids }.forEach { id ->
                running.remove(id)?.let { it.lane.retire(); it.job.cancel() }
                samples.update { it - id }
            }
            work.forEach { item ->
                val id = item.sensor.id
                val key = item.sensor.readIdentity() to item.retryRevision
                val old = running[id]
                if (old != null && old.key == key) {
                    old.demand.value = item
                } else {
                    old?.let { it.lane.retire(); it.job.cancel() }
                    val lane = SensorLane(id, item.sensor.readIdentity(), samples)
                    val state = MutableStateFlow(item)
                    running[id] = Running(key, lane, state, scope.launch { sensorLoop(lane, state, reader, clock) })
                }
            }
        }
    } finally {
        supervisor.cancel()
    }
}

/** What one sensor's loop has published; [retire] guarantees that a replaced loop never publishes again. */
private class SensorLane(
    private val id: PanelMetric, val identity: CustomReadIdentity,
    private val samples: MutableStateFlow<Map<PanelMetric, MetricSample>>,
) {
    private val lock = Any()
    private var retired = false

    fun retire() = synchronized(lock) { retired = true }

    fun publish(sample: MetricSample) = synchronized(lock) {
        if (!retired) {
            val published = sample.copy(customDefinition = identity)
            samples.update { it + (id to published) }
        }
    }

    /** The fresh read is overdue: the value on show stays but reads Stale until [publish] brings the late result. */
    fun markStale() = synchronized(lock) {
        if (!retired) {
            samples.update { all ->
                val current = all[id]
                if (current?.state == SampleState.Ready && current.value != null) {
                    all + (id to current.copy(state = SampleState.Stale, reason = "Fresh reading is late"))
                } else all
            }
        }
    }
}

private fun intervalOf(demand: CustomDemand) = maxOf(demand.intervalMillis, demand.sensor.descriptor().minimumMillis)

/** First grid tick (start + k·interval) strictly after [time]. */
private fun gridAfter(start: Long, interval: Long, time: Long) = start + ((time - start) / interval + 1) * interval

/** First grid tick at or after [time]. */
private fun gridAtOrAfter(start: Long, interval: Long, time: Long) =
    if (time <= start) start else start + (time - start + interval - 1) / interval * interval

private suspend fun sensorLoop(
    lane: SensorLane, demand: MutableStateFlow<CustomDemand>, reader: CustomAcquisition?, clock: MonotonicClock,
) = coroutineScope {
    val loop = this
    lane.publish(MetricSample.waiting("Waiting for custom source"))
    val start = clock.millis()
    val blockedUntil = AtomicLong(0)
    var failures = 0
    var inFlight: Job? = null
    var nextAt = start
    while (true) {
        val interval = intervalOf(demand.value)
        val wait = nextAt - clock.millis()
        if (wait > 0) {
            // A new interval re-grids the loop at once, so a long wait never outlives its setting.
            val changed = withTimeoutOrNull(wait) { demand.map(::intervalOf).first { it != interval } } != null
            if (changed) {
                nextAt = gridAtOrAfter(start, intervalOf(demand.value), clock.millis())
                continue
            }
        }
        val now = clock.millis()
        if (now < blockedUntil.get()) {
            nextAt = gridAtOrAfter(start, interval, blockedUntil.get())
            continue
        }
        nextAt = gridAfter(start, interval, maxOf(now, nextAt))
        if (inFlight?.isActive == true) {
            // The tick is skipped, never queued. The last value stays on show but reads Stale; the late
            // result is published (Ready again) when it arrives, and the engine timeout ends a hung read.
            lane.markStale()
            continue
        }
        val sensor = demand.value.sensor
        inFlight = launch {
            val result = readOnce(sensor, reader)
            lane.publish(result)
            failures = if (result.state == SampleState.Ready) 0 else (failures + 1).coerceAtMost(5)
            blockedUntil.set(if (failures == 0) 0 else clock.millis() + minOf(60_000L, 5_000L shl (failures - 1)))
            // A user grant ends a permission wait; Shell Link can start on its own, so keep retrying for it.
            if (sensor.binding == null || result.state == SampleState.PermissionRequired && result.missingAccess != Access.ShellLink) {
                loop.cancel()
            }
        }
    }
}

private suspend fun readOnce(sensor: CustomSensor, reader: CustomAcquisition?): MetricSample {
    val kind = sensor.recipe?.sourceKind
    return when {
        sensor.recipe == null || sensor.binding == null ->
            MetricSample.unavailable(ProblemKind.SourceUnbound(), Brief.Unbound)
        reader == null -> MetricSample.unavailable(ProblemKind.ReaderUnavailable(), Brief.Unsupported)
        else -> try {
            withTimeoutOrNull(kind!!.timeoutMillis + TimeoutGraceMillis) { reader.read(sensor) }
                ?: MetricSample.unavailable(ProblemKind.SourceTimedOut(), Brief.Timeout)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { MetricSample.unavailable(ProblemKind.SourceFailed(), Brief.IoError) }
    }
}
