package ds.cooltool.metrics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*

/** CPU usage and policy frequency stay independent; the engine retains row publication clocks. */
@OptIn(ExperimentalCoroutinesApi::class)
class CpuMethodSource(private val system: MetricSource, private val frequency: MetricSource) : MetricSource {
    override val metrics = setOf(PanelMetric.CpuSystem, PanelMetric.CpuFrequency)
    init {
        require(system.metrics == setOf(PanelMetric.CpuSystem))
        require(frequency.metrics == setOf(PanelMetric.CpuFrequency))
    }

    override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> = flow {
        coroutineScope {
            fun frequencyRequest(options: SourceRequest) =
                options.copy(intervals = options.intervals.filterKeys { it == PanelMetric.CpuFrequency })
            fun systemRequest(options: SourceRequest) =
                options.copy(intervals = options.intervals.filterKeys { it == PanelMetric.CpuSystem })
            val frequencyRequest = request.map(::frequencyRequest).stateIn(this, SharingStarted.Eagerly, frequencyRequest(request.value))
            val systemRequest = request.map(::systemRequest).stateIn(this, SharingStarted.Eagerly, systemRequest(request.value))
            fun activeFrames(source: MetricSource, options: StateFlow<SourceRequest>) =
                options.map { it.intervals.isNotEmpty() }.distinctUntilChanged().flatMapLatest { active ->
                    if (active) source.frames(options).onStart { emit(emptyMap()) } else flowOf(emptyMap())
                }
            emitAll(combine(activeFrames(system, systemRequest), activeFrames(frequency, frequencyRequest), request) { cpu, clocks, options ->
                val result = clocks.toMutableMap()
                if (PanelMetric.CpuSystem in options.intervals) {
                    val sample = cpu[PanelMetric.CpuSystem]?.takeIf { it.cpuMethod == options.cpuMethod }
                    result[PanelMetric.CpuSystem] = normalizeCpuSample(
                        sample ?: MetricSample.waiting("Starting ${options.cpuMethod.title}"), options.cpuMethod,
                    ).copy(cpuShowRaw = options.cpuShowRaw)
                }
                result
            })
        }
    }
}
