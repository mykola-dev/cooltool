package ds.cooltool.sensors

import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

/** While Shell Link is off every metric shows Needs Shell Link; polling starts when it runs. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun MetricSource.whileShellLinkRuns(shell: ShellReader, polling: () -> Flow<Map<PanelMetric, MetricSample>>) =
    shell.running.flatMapLatest { running ->
        if (running) polling() else flowOf(metrics.associateWith { shellLinkRequired() })
    }

private fun ShellResult.failure(source: String): MetricSample? = when (this) {
    is ShellResult.Text -> null
    ShellResult.NotRunning -> shellLinkRequired()
    is ShellResult.Failed -> MetricSample.unavailable("Shell Link could not read $source: ${problem.english}", brief)
}

/**
 * CPU, GPU and skin temperatures from the thermal HAL, one helper request per poll. Each poll runs
 * `dumpsys`, so the three follow the Process run interval ([SamplingSettings.processMillis]).
 */
class ThermalShellSource(private val shell: ShellReader) : MetricSource {
    override val metrics = setOf(PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature)
    private val types = mapOf(PanelMetric.CpuTemperature to ThermalType.Cpu,
        PanelMetric.GpuTemperature to ThermalType.Gpu, PanelMetric.SkinTemperature to ThermalType.Skin)

    override fun frames(request: StateFlow<SourceRequest>) = whileShellLinkRuns(shell) {
        pollingFrames(metrics, request, minimumMillis = MinProcessMillis) { options, at ->
            val wanted = metrics.filter { it in options.intervals }.ifEmpty { metrics }
            val result = shell.read(ShellRequest.Thermal)
            result.failure("thermal service")?.let { failed -> return@pollingFrames wanted.associateWith { failed } }
            val temperatures = decodeThermalHal((result as ShellResult.Text).text)
            wanted.associateWith { thermalSample(temperatures, types.getValue(it), at) }
        }
    }
}

/** System disk read and write rates from the selected [DiskMethod]; counters restart on a method change. */
class DiskShellSource(private val shell: ShellReader) : MetricSource {
    override val metrics = diskMetrics

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun frames(request: StateFlow<SourceRequest>) = request.map { it.diskMethod }.distinctUntilChanged()
        .flatMapLatest { method ->
            whileShellLinkRuns(shell) {
                flow {
                    val read = CounterRate()
                    val written = CounterRate()
                    val (wire, file) = when (method) {
                        DiskMethod.PagingCounters -> ShellRequest.VmStat to "/proc/vmstat"
                        DiskMethod.DiskStatistics -> ShellRequest.DiskStats to "/proc/diskstats"
                    }
                    emitAll(pollingFrames(metrics, request) { options, at ->
                        val result = shell.read(wire)
                        result.failure(file)?.let { failed ->
                            read.reset(); written.reset()
                            return@pollingFrames metrics.associateWith { failed }
                        }
                        val text = (result as ShellResult.Text).text
                        val totals = when (method) {
                            DiskMethod.PagingCounters -> decodeVmStat(text)
                            DiskMethod.DiskStatistics -> decodeDiskStats(text)
                        } ?: return@pollingFrames metrics.associateWith { MetricSample.unavailable("No disk counters in $file", Brief.NoData) }
                        val gap = maxOf(options.intervalMillis * 5, 10_000)
                        mapOf(PanelMetric.DiskRead to read.sample(totals.readBytes, at, gap),
                            PanelMetric.DiskWrite to written.sample(totals.writtenBytes, at, gap))
                    })
                }
            }
        }
}
