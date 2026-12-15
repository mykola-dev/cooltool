package ds.cooltool.sensors

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.health.SystemHealthManager
import ds.cooltool.metrics.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(ExperimentalCoroutinesApi::class)
class SystemCpuMetricSource(private val shell: ShellReader) : MetricSource {
    override val metrics = setOf(PanelMetric.CpuSystem)
    override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> =
        combine(request.map { it.cpuMethod }.distinctUntilChanged(), shell.running) { method, running -> method to running }
            .distinctUntilChanged().flatMapLatest { (method, running) -> if (method.shellLink && !running) {
                flowOf(mapOf(PanelMetric.CpuSystem to shellLinkRequired().copy(cpuMethod = method)))
            } else flow<Map<PanelMetric, MetricSample>> {
        val reducer = SystemCpuRate()
        val idle = CpuIdleRate()
        emit(mapOf(PanelMetric.CpuSystem to MetricSample.waiting("Starting ${method.title}").copy(cpuMethod = method)))
        emitAll(pollingFrames(metrics, request, minimumMillis = method.minimumMillis, stopOnUnavailable = true) { _, at ->
            val reading = try {
                when (method) {
                    CpuMethod.KernelTime -> when (val result = shell.read(ShellRequest.ProcStat)) {
                        is ShellResult.Text -> reducer.sample(decodeProcStat(result.text.substringBefore('\n')), at)
                        ShellResult.NotRunning -> shellLinkRequired()
                        is ShellResult.Failed -> MetricSample.unavailable("Shell Link could not read /proc/stat: ${result.problem.english}", result.brief)
                    }
                    CpuMethod.IdleEstimate -> idle.sample(readIdleSnapshot(), at)
                    CpuMethod.SchedulerEstimate -> {
                        val online = readOnlineCpus()
                        val text = readCpuText(File("/sys/devices/system/cpu/cpu0/core_ctl/global_state"))
                        if (online != readOnlineCpus()) MetricSample.waiting("Online CPUs changed during WALT read")
                        else decodeWalt(text, online, at)
                    }
                    CpuMethod.LoadAverage -> {
                        val online = readOnlineCpus()
                        val raw = readSystemLoad(at)
                        if (online != readOnlineCpus()) MetricSample.waiting("Online CPUs changed during load acquisition")
                        else raw.copy(cpuReference = online.size.toDouble())
                    }
                }
            } catch (_: IOException) {
                reducer.sample(null, at)
                idle.sample(null, at)
                MetricSample.unavailable("${method.title} is absent, unreadable or incomplete. Choose another method or retry; no fallback", Brief.IoError)
            } catch (_: SecurityException) {
                MetricSample.unavailable("Android denied ${method.title}; choose another method", Brief.Permission)
            }
            mapOf(PanelMetric.CpuSystem to reading.copy(cpuMethod = method))
        }.map { frame -> frame.mapValues { (_, sample) -> sample.copy(cpuMethod = method) } })
    } }
}

/** Bounded kernel-file reads; no subprocess, root, shell or device-brand checks. */
private fun readCpuText(file: File): String = file.bufferedReader().use { reader ->
    val chars = CharArray(65_537)
    var count = 0
    while (count < chars.size) {
        val read = reader.read(chars, count, chars.size - count)
        if (read < 0) break
        count += read
    }
    if (count == 0 || count > 65_536) throw IOException("Invalid CPU document size")
    String(chars, 0, count)
}

private val cpuRoot = File("/sys/devices/system/cpu")
private fun readOnlineCpus() = decodeCpuList(readCpuText(cpuRoot.resolve("online")))
    ?: throw IOException("Invalid online CPU list")

private fun readIdleSnapshot(): CpuIdleSnapshot? {
    val online = readOnlineCpus()
    val awake = SystemClock.uptimeMillis()
    val elapsed = SystemClock.elapsedRealtime()
    val times = online.associateWith { cpu ->
        val directory = cpuRoot.resolve("cpu$cpu/cpuidle")
        fun states() = directory.listFiles()?.filter { it.name.matches(Regex("state[0-9]+")) }
            ?.takeIf { it.size in 1..32 } ?: throw IOException("Incomplete idle states")
        val listed = states()
        val values = listed.associate { state ->
            val time = readCpuText(state.resolve("time")).trim().toLongOrNull()?.takeIf { it >= 0 }
                ?: throw IOException("Invalid idle counter")
            state.name to time
        }
        if (states().map { it.name }.toSet() != values.keys) throw IOException("Idle states changed during read")
        values
    }
    // Read skew must be small relative to the 10 s minimum window.
    if (readOnlineCpus() != online || SystemClock.uptimeMillis() - awake > 100 ||
        (SystemClock.elapsedRealtime() - elapsed) - (SystemClock.uptimeMillis() - awake) > 10) return null
    return CpuIdleSnapshot(times, awake, elapsed)
}

class ProcessCpuMetricSource : MetricSource {
    override val metrics = setOf(PanelMetric.CpuProcess)
    override fun frames(request: StateFlow<SourceRequest>) = flow {
        val reducer = ProcessCpuRate()
        emitAll(pollingFrames(metrics, request) { _, at ->
            mapOf(PanelMetric.CpuProcess to reducer.sample(Process.getElapsedCpuTime(), SystemClock.uptimeMillis(), at,
                Runtime.getRuntime().availableProcessors()))
        })
    }
}

class FrequencyMetricSource : MetricSource {
    override val metrics = setOf(PanelMetric.CpuFrequency)
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun frames(request: StateFlow<SourceRequest>) =
        request.map { it.cpuPolicy }.distinctUntilChanged().flatMapLatest { policy -> flow {
        emit(mapOf(PanelMetric.CpuFrequency to MetricSample.waiting("Reading selected $policy").copy(cpuPolicy = policy)))
        emitAll(pollingFrames(metrics, request) { _, at ->
        val directory = File("/sys/devices/system/cpu/cpufreq", policy)
        val sample = try {
            val cpus = readCpuText(directory.resolve("related_cpus")).trim().take(100)
            val khz = readCpuText(directory.resolve("scaling_cur_freq")).trim().toLongOrNull()
            decodeFrequency(khz, at).let {
                if (it.state == SampleState.Ready) {
                    val maximum = try {
                        readCpuText(directory.resolve("cpuinfo_max_freq")).trim().toLongOrNull()?.takeIf { value -> value > 0 }?.div(1000.0)
                    } catch (_: IOException) { null } catch (_: SecurityException) { null }
                    it.copy(reason = "$policy; related CPUs: $cpus. Reported clock, not CPU busy %", cpuReference = maximum)
                } else it
            }
        } catch (_: IOException) {
            MetricSample.unavailable("Selected $policy is absent or unreadable; no core-0 substitution", Brief.IoError)
        }
        mapOf(PanelMetric.CpuFrequency to sample)
    }.map { frame -> frame.mapValues { (_, sample) -> sample.copy(cpuPolicy = policy) } })
    } }
}

class HeadroomMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.CpuHeadroom)
    override fun frames(request: StateFlow<SourceRequest>) = flow {
        if (Build.VERSION.SDK_INT < 36) {
            emit(mapOf(PanelMetric.CpuHeadroom to MetricSample.unavailable("Requires Android API 36+", Brief.Unsupported)))
        } else {
            val manager = app.getSystemService(SystemHealthManager::class.java)
            if (manager == null) {
                emit(mapOf(PanelMetric.CpuHeadroom to MetricSample.unavailable("System health service unavailable", Brief.Unsupported)))
            } else {
                val minimum = try {
                    manager.cpuHeadroomMinIntervalMillis.coerceAtLeast(1_000)
                } catch (_: UnsupportedOperationException) {
                    emit(mapOf(PanelMetric.CpuHeadroom to MetricSample.unavailable("CPU headroom unsupported on this device", Brief.Unsupported)))
                    return@flow
                }
                emitAll(pollingFrames(metrics, request, minimum, stopWhen = { frame ->
                    frame.values.any { it.reason?.startsWith("CPU headroom unsupported") == true }
                }) { _, at ->
                    val sample = try {
                        val value = manager.getCpuHeadroom(null).toDouble()
                        if (!value.isFinite() || value !in 0.0..100.0) {
                            MetricSample.unavailable("No current CPU capacity estimate", Brief.NoData)
                        } else MetricSample.number(value, at)
                    } catch (_: UnsupportedOperationException) {
                        MetricSample.unavailable("CPU headroom unsupported on this device", Brief.Unsupported)
                    }
                    mapOf(PanelMetric.CpuHeadroom to sample.copy(
                        reason = listOfNotNull(sample.reason, "Platform acquisition minimum: $minimum ms").joinToString(". "),
                    ))
                })
            }
        }
    }.flowOn(Dispatchers.IO)
}
