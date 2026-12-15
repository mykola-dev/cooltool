package ds.cooltool.metrics

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** React to cadence edits without restarting an active source or its counter baseline. */
suspend fun awaitNextSample(
    request: StateFlow<SourceRequest>,
    startedAt: Long,
    clock: MonotonicClock,
    minimumMillis: Long = 0,
) {
    while (true) {
        val current = request.value
        val remaining = current.intervalMillis.coerceAtLeast(minimumMillis) - (clock.millis() - startedAt)
        if (remaining <= 0) return
        val changed = withTimeoutOrNull(remaining) { request.first { it != current } } ?: return
        if (changed.cpuPolicy != current.cpuPolicy || changed.storageVolume != current.storageVolume ||
            changed.clockPattern != current.clockPattern) return
    }
}
