package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** One worker per acquisition source, independent publication deadlines per metric. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogMonitor(
    sources: List<MetricSource>,
    private val appearance: Flow<PanelAppearance>,
    private val settings: Flow<SamplingSettings>,
    private val clock: MonotonicClock,
    scope: CoroutineScope,
    customAcquisition: CustomAcquisition? = null,
    /** Every custom sensor reads in its own coroutine on this dispatcher; tests pass their own scheduler. */
    customDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Monitor {
    init {
        require(sources.flatMap { it.metrics }.let { it.size == it.distinct().size }) { "Duplicate metric source" }
        require(sources.flatMap { it.metrics }.toSet() == PanelMetric.entries.toSet()) { "Incomplete source registry" }
    }
    private val interactive = MutableStateFlow(true)
    override fun setInteractive(interactive: Boolean) { this.interactive.value = interactive }
    private val inspections = MutableStateFlow<Map<PanelMetric, Int>>(emptyMap())
    private val panelConsumers = MutableStateFlow(0)
    private val catalogConsumers = MutableStateFlow(0)
    private val capabilityRevision = MutableStateFlow(0L)
    private val previewReadings = PreviewReadings()
    override fun refreshCapabilities() { capabilityRevision.update { it + 1 } }
    private val demand = combine(appearance, settings, inspections, panelConsumers, catalogConsumers) { panel, sampling, inspecting, consumers, catalogs ->
        val intervals = (if (consumers > 0) panel.samplingIntervals(sampling) else emptyMap()).toMutableMap()
        val viewed = inspecting.keys + if (catalogs > 0) panel.listedSensors else emptyList()
        viewed.forEach { metric ->
            if (metric in panel.registry && metric !in panel.disabledMetrics) {
                val millis = if (metric == PanelMetric.Audio) panel.equalizerMillis.toLong() else sampling.effectiveMillis(metric, panel.registry)
                // The editor shows Auto bounds and Percent text, both of which need the measured total.
                (listOf(metric) + listOfNotNull(capacityMetric(metric))).forEach {
                    intervals[it] = minOf(intervals[it] ?: Long.MAX_VALUE, millis)
                }
            }
        }
        // A derived sensor reads its built-in source at its own interval, unless that source is switched off.
        panel.registry.customSensors.forEach { sensor ->
            val source = sensor.derivedSource ?: return@forEach
            val millis = intervals[sensor.id] ?: return@forEach
            if (source !in panel.disabledMetrics) intervals[source] = minOf(intervals[source] ?: Long.MAX_VALUE, millis)
        }
        SourceRequest(
            intervals.filterKeys { !it.isCustom },
            sampling.cpuPolicy, sampling.storageVolume,
            sampling.clockPattern,
            sampling.cpuMethod,
            sampling.cpuShowRaw,
            sampling.memoryMethod,
            sampling.diskMethod,
            sampling.network,
            sampling.notifications,
        )
    }
    private val customDemand = combine(appearance, settings, inspections,
        combine(panelConsumers, catalogConsumers) { panel, catalog -> panel to catalog }, capabilityRevision) {
        panel, sampling, inspecting, consumers, revision ->
        val ids = (if (consumers.first > 0) panel.requestedMetrics else emptySet()) + inspecting.keys +
            if (consumers.second > 0) panel.listedSensors else emptyList()
        panel.registry.customSensors.filter { it.id in ids && it.id !in panel.disabledMetrics && it.derivedSource == null }.map {
            CustomDemand(it, sampling.effectiveMillis(it.id, panel.registry), revision)
        }
    }.distinctUntilChanged()
    private val customReadings = customFrames(combine(customDemand, interactive) { work, awake -> if (awake) work else emptyList() }, customAcquisition, clock, customDispatcher)

    private fun worker(source: MetricSource): Flow<Map<PanelMetric, MetricSample>> = channelFlow {
        val request = MutableStateFlow(SourceRequest())
        launch {
            demand.collect { value ->
                request.value = value.copy(intervals = value.intervals.filterKeys { it in source.metrics })
            }
        }
        // What this worker last published, carried into a restart (an access change, screen on).
        val kept = MutableStateFlow<Map<PanelMetric, MetricSample>>(emptyMap())
        combine(request.map { it.intervals.isNotEmpty() }.distinctUntilChanged(), capabilityRevision, interactive) { active, revision, awake ->
            (active && awake) to revision
        }.collectLatest { (active, _) ->
            coroutineScope {
            if (!active) {
                if (interactive.value) {
                    kept.value = emptyMap()
                    send(emptyMap())
                }
                return@coroutineScope
            }
            val latest = MutableStateFlow<Map<PanelMetric, MetricSample>>(emptyMap())
            // A restarted source starts again from Waiting. Its last reading stays on screen through
            // that warmup instead of blinking empty; any non-Waiting sample replaces it at once.
            val carried = kept.value.filterValues { it.state.hasReading && it.value != null }
            val published = MutableStateFlow(carried)
            launch { published.collect { kept.value = it; send(it) } }
            launch {
                try {
                    source.frames(request).collect { frame ->
                        latest.value = frame.mapValues { (metric, sample) ->
                            val old = latest.value[metric]
                            when {
                                sample.state == SampleState.Stale && old?.value != null &&
                                    sample.cpuMethod == old.cpuMethod && sample.cpuPolicy == old.cpuPolicy &&
                                    sample.memoryMethod == old.memoryMethod ->
                                    sample.copy(value = old.value, sampledAtMillis = old.sampledAtMillis,
                                        cpuRawValue = old.cpuRawValue, cpuReference = old.cpuReference)
                                sample.state != SampleState.Ready && sample.state != SampleState.PermissionRequired &&
                                    old?.sampledAtMillis != null && sample.cpuMethod == old.cpuMethod &&
                                    sample.cpuPolicy == old.cpuPolicy && sample.memoryMethod == old.memoryMethod ->
                                    sample.copy(sampledAtMillis = old.sampledAtMillis)
                                else -> sample
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    latest.value = source.metrics.associateWith { metric ->
                        MetricSample.unavailable("Source failed; disable/re-enable to retry", Brief.Failed).copy(
                            cpuMethod = request.value.cpuMethod.takeIf { metric == PanelMetric.CpuSystem },
                            memoryMethod = request.value.memoryMethod.takeIf { metric in memoryMetrics },
                            cpuPolicy = request.value.cpuPolicy.takeIf { metric == PanelMetric.CpuFrequency },
                        )
                    }
                }
            }
            source.metrics.forEach { metric ->
                launch {
                    request.map { it.intervals[metric] != null }.distinctUntilChanged().collectLatest { enabled ->
                        if (!enabled) {
                            published.update { it - metric }
                            return@collectLatest
                        }
                        var lastPublished: Long? = null
                        var held = metric in carried
                        combine(
                            latest.map { it[metric] ?: MetricSample() }.distinctUntilChanged(),
                            request.map { it.intervals[metric] }.distinctUntilChanged(),
                         ) { sample, interval -> sample to interval }.transformLatest { (sample, interval) ->
                             if (interval != null) {
                                 val previous = published.value[metric]
                                 // A changed source option is a new reading, not another sample within the interval.
                                 if (previous == null || sample.sourceOptions() != previous.sourceOptions()) lastPublished = null
                                 val remaining = lastPublished?.let { interval - (clock.millis() - it) } ?: 0
                                if (sample.state == SampleState.Ready && remaining > 0) delay(remaining)
                                // Warmup that outlasts a late reading gives up the carried one.
                                if (held && sample.state == SampleState.Waiting) delay(staleAfterMillis(interval))
                                emit(sample)
                                // A polled reading whose successor is late keeps its value and reads Stale until the
                                // fresh one arrives (event-driven sensors only change when the world does).
                                if (sample.state == SampleState.Ready && sample.value != null && !MetricCatalog[metric].eventDriven) {
                                    delay(staleAfterMillis(interval))
                                    emit(sample.copy(state = SampleState.Stale, reason = "Fresh reading is late"))
                                }
                            }
                        }.collect { sample ->
                            held = false
                            lastPublished = if (sample.state == SampleState.Ready) clock.millis() else null
                            published.update { it + (metric to sample) }
                        }
                    }
                }
            }
            }
        }
    }

    private val shared: Flow<PanelSnapshot> = flow {
        val histories = mutableMapOf<PanelMetric, PanelHistory>()
        var tickCount = 0L
        val laneTicks = mutableMapOf<PanelMetric, Long>()
        val deadlines = mutableMapOf<PanelMetric, Long>()
        var previousIntervals = emptyMap<PanelMetric, Long>()
        var lastSnapshot = PanelSnapshot()
        var lastReadings = emptyMap<PanelMetric, MetricSample>()
        var lastSampling: SamplingSettings? = null
        var resumeReadings = emptyMap<PanelMetric, MetricSample>()
        val derivations = DerivedReadings()
        // The chart redraws on its own cadence, only while a lane shows a history.
        val ticks = combine(appearance, panelConsumers, interactive) { style, consumers, awake ->
            if (awake && consumers > 0) style.historyMetrics.filter { it !in style.disabledMetrics }
                .associateWith(style::chartInterval) else emptyMap()
        }.distinctUntilChanged().flatMapLatest { intervals ->
            val now = clock.millis()
            deadlines.keys.retainAll(intervals.keys)
            intervals.forEach { (metric, millis) ->
                if (previousIntervals[metric] != millis) deadlines[metric] = now + millis
            }
            previousIntervals = intervals
            if (intervals.isEmpty()) flow { emit(emptyMap<PanelMetric, Long>()); awaitCancellation() }
            else combine(intervals.map { (metric, millis) ->
                flow {
                    emit(metric to laneTicks.getOrPut(metric) { ++tickCount })
                    while (true) {
                        delay((deadlines.getValue(metric) - clock.millis()).coerceAtLeast(0))
                        deadlines[metric] = clock.millis() + millis
                        laneTicks[metric] = ++tickCount
                        emit(metric to tickCount)
                    }
                }
            }) { frames -> frames.toMap() }
        }
        emitAll(combine(
            combine(sources.map(::worker) + customReadings) { frames ->
                buildMap<PanelMetric, MetricSample> {
                    for (frame in frames) putAll(frame)
                }
            },
            combine(appearance, ticks, ::Pair), panelConsumers, settings, interactive,
        ) { readings, (style, tick), consumers, sampling, awake ->
            if (!awake || !interactive.value) {
                resumeReadings = lastReadings
                return@combine lastSnapshot
            }
            // On resume, keep the last displayed sample through source warmup only.
            // New permission/error states and changed source options still publish normally.
            val resumed = resumeReadings.filter { (id, previous) ->
                if (sampling != lastSampling) return@filter false
                val incoming = readings[id]
                incoming == null || incoming.state == SampleState.Waiting || incoming == previous
            }
            resumeReadings = resumed
            val raw = (readings + resumed).filterKeys { it in style.registry }
            val current = derivations.update(style, raw.mapValues { (metric, sample) ->
                when {
                    metric.isCustom && sample.customDefinition != style.registry.readIdentity(metric) ->
                        MetricSample.waiting("Custom recipe changed; awaiting fresh sample")
                    metric in memoryMetrics && (sample.memoryMethod ?: MemoryMethod.Android) != sampling.memoryMethod ->
                        MetricSample.waiting("Starting ${sampling.memoryMethod.title}").copy(memoryMethod = sampling.memoryMethod)
                    metric == PanelMetric.CpuSystem && (sample.cpuMethod ?: CpuMethod.KernelTime) != sampling.cpuMethod ->
                        MetricSample.waiting("Starting ${sampling.cpuMethod.title}").copy(cpuMethod = sampling.cpuMethod)
                    metric == PanelMetric.CpuFrequency && sample.cpuPolicy != null && sample.cpuPolicy != sampling.cpuPolicy ->
                        MetricSample.waiting("Reading selected policy").copy(cpuPolicy = sampling.cpuPolicy)
                    metric == PanelMetric.CpuSystem -> sample.copy(cpuShowRaw = sampling.cpuShowRaw)
                        .withCpuMaximum(style.cpuRanges[sampling.cpuMethod]?.maximum)
                    else -> sample
                }
            })
            val displayed = current.mapValues { (metric, sample) ->
                (capacityMetric(metric)?.let { current[it]?.plotValue() }?.takeIf { it > 0 }
                    ?.let { sample.copy(capacity = it) } ?: sample).shownAs(metric, style.amountShown(metric))
            }
            val selected = if (consumers > 0) style.historyMetrics.filter { it !in style.disabledMetrics } else emptyList()
            // A sensor that leaves the chart releases its history; one that returns starts afresh.
            histories.keys.retainAll(selected.toSet())
            val now = clock.millis()
            PanelSnapshot(displayed.filterKeys { it !in style.disabledMetrics },
                selected.associateWith { histories.getOrPut(it, ::PanelHistory).update(it, displayed, now,
                    tick[it] ?: laneTicks.getOrPut(it) { ++tickCount }) },
                sampling.cpuMethod)
                .also {
                    lastSnapshot = it
                    lastReadings = raw
                    lastSampling = sampling
                    previewReadings.record(it, style, sampling)
                }
        })
    }.stateIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), PanelSnapshot())

    override val panel: Flow<PanelSnapshot> = flow {
        panelConsumers.update { it + 1 }
        try { emitAll(shared) } finally { panelConsumers.update { it - 1 } }
    }

    override val preview: Flow<PanelSnapshot> = combine(panel, appearance, settings) { snapshot, style, sampling ->
        previewReadings.merge(snapshot, style, sampling)
    }

    override val catalog: Flow<PanelSnapshot> = flow {
        catalogConsumers.update { it + 1 }
        try { emitAll(shared) } finally { catalogConsumers.update { it - 1 } }
    }

    override fun inspect(metric: PanelMetric): Flow<MetricSample> = flow {
        inspections.update { it + (metric to ((it[metric] ?: 0) + 1)) }
        try {
            emitAll(combine(shared, appearance) { snapshot, style ->
                if (metric in style.disabledMetrics) MetricSample.unavailable("Sensor is disabled", Brief.Disabled)
                else snapshot.readings[metric] ?: if (metric !in style.registry) MetricSample.unavailable("Sensor deleted", Brief.Disabled)
                else MetricSample()
            }.distinctUntilChanged())
        } finally {
            inspections.update {
                val count = (it[metric] ?: 1) - 1
                if (count == 0) it - metric else it + (metric to count)
            }
        }
    }
}

/** How long after a published reading its successor may stay away before the reading counts as late. */
internal fun staleAfterMillis(interval: Long) = interval + maxOf(1_000L, interval / 2)

/** What a sample was read with; a change publishes at once instead of waiting out the interval. */
private fun MetricSample.sourceOptions(): List<Any?> = listOf(
    memoryMethod, cpuMethod, cpuPolicy, customDefinition, network, notifications,
    (value as? MetricValue.Clock)?.pattern,
)
