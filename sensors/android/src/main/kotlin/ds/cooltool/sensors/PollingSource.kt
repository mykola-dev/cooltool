package ds.cooltool.sensors

import android.os.SystemClock
import ds.cooltool.metrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlin.coroutines.CoroutineContext
import timber.log.Timber

internal val AndroidMonotonicClock = MonotonicClock(SystemClock::elapsedRealtime)

internal fun pollingFrames(
    metrics: Set<PanelMetric>,
    request: StateFlow<SourceRequest>,
    minimumMillis: Long = 0,
    stopOnUnavailable: Boolean = false,
    stopWhen: (Map<PanelMetric, MetricSample>) -> Boolean = { false },
    clock: MonotonicClock = AndroidMonotonicClock,
    context: CoroutineContext = Dispatchers.IO,
    read: suspend (SourceRequest, Long) -> Map<PanelMetric, MetricSample>,
) = flow {
    var failures = 0
    while (true) {
        val at = clock.millis()
        val frame = try {
            read(request.value, at).also { failures = 0 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            if (failures == 0) Timber.w("Sensor polling permission rejected")
            failures = (failures + 1).coerceAtMost(5)
            metrics.associateWith { MetricSample.permission("Android denied this source") }
        } catch (_: Exception) {
            if (failures == 0) Timber.w("Sensor polling failed; backing off")
            failures = (failures + 1).coerceAtMost(5)
            metrics.associateWith { MetricSample(SampleState.Stale, reason = "Read failed; retrying with backoff") }
        }
        emit(frame)
        if (stopWhen(frame) || frame.values.all { it.state == SampleState.PermissionRequired } ||
            stopOnUnavailable && frame.values.all { it.state == SampleState.Unavailable }) return@flow
        val backoff = if (failures == 0) 0 else (1_000L shl failures).coerceAtMost(30_000)
        awaitNextSample(request, at, clock, maxOf(minimumMillis, backoff))
    }
}.flowOn(context)
