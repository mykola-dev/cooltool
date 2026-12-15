package ds.cooltool.metrics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

/** One acquisition for all RAM rows; publication deadlines remain owned by the monitor. */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryMethodSource(
    private val read: suspend (MemoryMethod) -> MemoryFrame?,
    private val clock: MonotonicClock,
) : MetricSource {
    override val metrics = memoryMetrics
    override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> =
        request.map { it.memoryMethod }.distinctUntilChanged().flatMapLatest { method ->
            flow {
                emit(metrics.associateWith {
                    MetricSample.waiting("Starting ${method.title}").copy(memoryMethod = method)
                })
                while (true) {
                    val at = clock.millis()
                    val values = decodeMemory(read(method))
                    emit(mapOf(PanelMetric.MemoryAvailable to values.available, PanelMetric.MemoryTotal to values.total).entries.associate { (metric, value) ->
                        metric to (if (value is AvailableMemory.Ready) {
                            MetricSample.number(value.bytes / 1_048_576.0, at)
                        } else MetricSample.unavailable("${method.title}: memory source unreadable or invalid", Brief.IoError))
                            .copy(memoryMethod = method)
                    })
                    awaitNextSample(request, at, clock)
                }
            }
        }
}
