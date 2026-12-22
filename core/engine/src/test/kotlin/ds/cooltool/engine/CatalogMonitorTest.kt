package ds.cooltool.engine

import ds.cooltool.access.Access
import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogMonitorTest {
    @Test fun historyLanesAdvanceOnTheirOwnIntervalsWithoutChangingSampling() = runTest {
        val fast = PanelMetric.CpuHeadroom
        val slow = PanelMetric.BatteryLevel
        var acquisitions = 0
        val source = object : MetricSource {
            override val metrics = setOf(fast, slow)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                while (true) {
                    acquisitions++
                    emit(metrics.associateWith { MetricSample.number(42.0, testScheduler.currentTime) })
                    delay(2_000)
                }
            }
        }
        val style = MutableStateFlow(PanelAppearance(visibleMetrics = emptySet(), charts = listOf(
            ChartLane(fast.chartSource()), ChartLane(slow.chartSource())), chartSettings = mapOf(
            fast.chartSource() to ChartSettings(intervalMillis = 250), slow.chartSource() to ChartSettings(intervalMillis = 750))))
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), style, MutableStateFlow(SamplingSettings()),
            MonotonicClock { testScheduler.currentTime }, backgroundScope)
        var latest = PanelSnapshot()
        val panel = backgroundScope.launch { monitor.panel.collect { latest = it } }
        runCurrent()
        advanceTimeBy(1_500); runCurrent()
        assertEquals(7, latest.histories.getValue(fast).size)
        assertEquals(3, latest.histories.getValue(slow).size)
        assertEquals(1, acquisitions)
        advanceTimeBy(250); runCurrent()
        val before = latest.histories.getValue(slow).size
        style.value = style.value.withChartSettings(fast.chartSource(), ChartSettings(intervalMillis = 500))
        runCurrent()
        assertEquals(before, latest.histories.getValue(slow).size)
        advanceTimeBy(500); runCurrent()
        assertEquals(before + 1, latest.histories.getValue(slow).size)
        panel.cancel()
    }

    @Test fun unplacedDetailCanDisableAndReenableItsSourceWithoutPanelDemand() = runTest {
        val metric = PanelMetric.GnssSatellites
        val style = MutableStateFlow(PanelAppearance.fresh())
        var starts = 0
        var stops = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                try {
                    emit(mapOf(metric to MetricSample.number(starts.toDouble(), testScheduler.currentTime)))
                    awaitCancellation()
                } finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), style,
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val samples = mutableListOf<MetricSample>()
        val page = backgroundScope.launch { monitor.inspect(metric).collect { samples += it } }
        runCurrent()
        assertFalse(metric in style.value.requestedMetrics)
        assertEquals(1, starts)
        style.value = style.value.withSensorEnabled(metric, false)
        runCurrent()
        assertEquals(1, stops)
        assertEquals(Brief.Disabled, samples.last().brief)
        style.value = style.value.withSensorEnabled(metric, true)
        runCurrent()
        assertEquals(2, starts)
        assertEquals(MetricValue.Number(2.0), samples.last().value)
        assertFalse(metric in style.value.requestedMetrics)
        page.cancel(); runCurrent()
        assertEquals(2, stops)
    }

    @Test fun sleepingEditorUsesCacheWhileDetailsWaitForFreshDataAndDoesNotPollInBackground() = runTest {
        val metric = PanelMetric.BatteryLevel
        val style = MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric),
            disabledMetrics = PanelMetric.entries.toSet() - metric))
        var starts = 0
        var stops = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                val generation = ++starts
                try {
                    kotlinx.coroutines.delay(300)
                    emit(mapOf(metric to MetricSample.number(generation.toDouble(), testScheduler.currentTime)))
                    awaitCancellation()
                } finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), style,
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val previews = mutableListOf<PanelSnapshot>()
        val first = backgroundScope.launch { monitor.preview.collect { previews += it } }
        runCurrent(); advanceTimeBy(300); runCurrent()
        assertEquals(MetricValue.Number(1.0), previews.last().readings[metric]?.value)
        first.cancel(); runCurrent()
        assertEquals(1, stops)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, starts)
        val second = backgroundScope.launch { monitor.preview.collect { previews += it } }
        val details = mutableListOf<MetricSample>()
        val page = backgroundScope.launch { monitor.inspect(metric).collect { details += it } }
        runCurrent()
        assertEquals(2, starts)
        assertEquals(SampleState.Stale, previews.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(1.0), previews.last().readings[metric]?.value)
        assertEquals(SampleState.Waiting, details.last().state)
        assertNull(details.last().value)
        advanceTimeBy(300); runCurrent()
        assertEquals(MetricValue.Number(2.0), previews.last().readings[metric]?.value)
        assertEquals(SampleState.Ready, previews.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(2.0), details.last().value)
        second.cancel(); page.cancel(); runCurrent()
        assertEquals(2, stops)
    }

    @Test fun leavingCatalogSleepsOnlyUnplacedSensorsWhileOverlayKeepsItsSource() = runTest {
        val placed = PanelMetric.BatteryLevel
        val unplaced = PanelMetric.CpuSystem
        val style = MutableStateFlow(PanelAppearance(visibleMetrics = setOf(placed), charts = listOf(ChartLane(ChartSource.History(placed))),
            disabledMetrics = PanelMetric.entries.toSet() - setOf(placed, unplaced)))
        val starts = mutableMapOf<PanelMetric, Int>()
        val stops = mutableMapOf<PanelMetric, Int>()
        fun source(metric: PanelMetric) = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts[metric] = (starts[metric] ?: 0) + 1
                try {
                    emit(mapOf(metric to MetricSample.number(50.0, testScheduler.currentTime)))
                    awaitCancellation()
                } finally { stops[metric] = (stops[metric] ?: 0) + 1 }
            }
        }
        val monitor = CatalogMonitor(listOf(source(placed), source(unplaced), unused(setOf(placed, unplaced))),
            style, MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val overlay = backgroundScope.launch { monitor.panel.collect() }
        var list = backgroundScope.launch { monitor.catalog.collect() }
        runCurrent()
        assertEquals(mapOf(placed to 1, unplaced to 1), starts)
        list.cancel(); runCurrent()
        assertEquals(mapOf(unplaced to 1), stops)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(mapOf(placed to 1, unplaced to 1), starts)
        list = backgroundScope.launch { monitor.catalog.collect() }
        runCurrent()
        assertEquals(mapOf(placed to 1, unplaced to 2), starts)
        list.cancel(); overlay.cancel(); runCurrent()
        assertEquals(mapOf(placed to 1, unplaced to 2), stops)
    }

    @Test fun masterSwitchStopsMeasuringEvenWithAnOpenSensorPage() = runTest {
        val metric = PanelMetric.BatteryLevel
        val appearance = MutableStateFlow(PanelAppearance(
            visibleMetrics = setOf(metric), gauges = setOf(metric), charts = listOf(ChartLane(ChartSource.History(metric)))))
        var starts = 0
        var stops = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                try {
                    emit(mapOf(metric to MetricSample.number(50.0, testScheduler.currentTime)))
                    awaitCancellation()
                } finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), appearance,
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val snapshots = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { snapshots += it } }
        val page = backgroundScope.launch { monitor.inspect(metric).collect() }
        runCurrent()
        assertEquals(1, starts)
        assertEquals(metric, snapshots.last().histories.keys.singleOrNull())
        appearance.value = appearance.value.withSensorEnabled(metric, false)
        runCurrent()
        assertEquals(1, stops)
        assertNull(snapshots.last().histories.keys.singleOrNull())
        assertTrue(snapshots.last().histories.values.singleOrNull().orEmpty().isEmpty())
        page.cancel(); runCurrent()
        assertEquals(1, stops)
        assertFalse(metric in snapshots.last().readings)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, starts)
        appearance.value = appearance.value.withGauge(metric, true)
        runCurrent()
        assertEquals(2, starts)
        // The lane stayed in place while off, so its history starts afresh.
        assertEquals(metric, snapshots.last().histories.keys.singleOrNull())
        assertEquals(MetricValue.Number(50.0), snapshots.last().readings[metric]?.value)
    }

    @Test fun catalogReadsEnabledUnplacedSensorsAndReleasesThemOnExit() = runTest {
        val metric = PanelMetric.BatteryLevel
        val appearance = MutableStateFlow(PanelAppearance(visibleMetrics = emptySet(),
            disabledMetrics = PanelMetric.entries.toSet() - metric))
        var starts = 0
        var stops = 0
        var otherStarts = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                assertEquals(750L, request.value.intervals[metric])
                try { emit(mapOf(metric to MetricSample.number(42.0, testScheduler.currentTime))); awaitCancellation() }
                finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics) { otherStarts++ }), appearance,
            MutableStateFlow(SamplingSettings(overrides = mapOf(metric to RefreshRate.Custom(750)))),
            MonotonicClock { testScheduler.currentTime }, backgroundScope)
        backgroundScope.launch { monitor.panel.collect() }
        runCurrent(); assertEquals(0, starts)
        val snapshots = mutableListOf<PanelSnapshot>()
        val catalog = backgroundScope.launch { monitor.catalog.collect { snapshots += it } }
        val details = backgroundScope.launch { monitor.inspect(metric).collect() }
        runCurrent()
        assertEquals(1, starts)
        assertEquals(MetricValue.Number(42.0), snapshots.last().readings[metric]?.value)
        appearance.value = appearance.value.withSensorEnabled(metric, false)
        runCurrent()
        assertEquals(1, stops)
        assertFalse(metric in snapshots.last().readings)
        advanceTimeBy(5000); runCurrent(); assertEquals(1, starts)
        appearance.value = appearance.value.withSensorEnabled(metric, true)
        runCurrent(); assertEquals(2, starts)
        details.cancel(); catalog.cancel(); runCurrent()
        assertEquals(2, stops)
        advanceTimeBy(5000); runCurrent()
        assertEquals(2, starts)
        assertEquals(0, otherStarts)
    }

    @Test fun sharesSourceAndChangesCadenceWithoutRestartingOrReadingHiddenSources() = runTest {
        val appearance = MutableStateFlow(PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable, PanelMetric.StorageAvailable)))
        val settings = MutableStateFlow(SamplingSettings(overrides = mapOf(
            PanelMetric.MemoryAvailable to RefreshRate.Custom(1_000),
            PanelMetric.StorageAvailable to RefreshRate.Custom(5_000),
        )))
        var starts = 0
        var stops = 0
        var reads = 0
        var hiddenStarts = 0
        val clock = MonotonicClock { testScheduler.currentTime }
        val memory = object : MetricSource {
            override val metrics = setOf(PanelMetric.MemoryAvailable, PanelMetric.StorageAvailable)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                try {
                    while (true) {
                        val at = clock.millis()
                        reads++
                        emit(metrics.associateWith { MetricSample.number(reads.toDouble(), at) })
                        awaitNextSample(request, at, clock)
                    }
                } finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(memory, unused(memory.metrics) { hiddenStarts++ }), appearance, settings, clock, backgroundScope)
        val values = mutableListOf<PanelSnapshot>()
        val preview = backgroundScope.launch { monitor.panel.collect { values += it } }
        val overlay = backgroundScope.launch { monitor.panel.collect() }
        runCurrent()
        assertEquals(1, starts)
        assertEquals(1, reads)
        assertEquals(0, hiddenStarts)
        assertEquals(MetricValue.Number(1.0), values.last().readings[PanelMetric.StorageAvailable]?.value)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(3, reads)
        assertEquals(MetricValue.Number(3.0), values.last().readings[PanelMetric.MemoryAvailable]?.value)
        assertEquals(MetricValue.Number(1.0), values.last().readings[PanelMetric.StorageAvailable]?.value)
        settings.value = settings.value.copy(overrides = settings.value.overrides + (PanelMetric.MemoryAvailable to RefreshRate.Custom(500)))
        runCurrent()
        advanceTimeBy(500); runCurrent()
        assertEquals(4, reads)
        assertEquals(1, starts)
        appearance.value = appearance.value.copy(textSp = 20f)
        runCurrent()
        assertEquals(1, starts)
        preview.cancel(); runCurrent()
        assertEquals(0, stops)
        overlay.cancel(); runCurrent()
        assertEquals(1, stops)
        val oldReads = reads
        advanceTimeBy(20_000); runCurrent()
        assertEquals(oldReads, reads)
        assertEquals(0, hiddenStarts)
    }

    @Test fun inspectionAcquiresAndReleasesDisabledMetricAndFailureDoesNotKillSiblings() = runTest {
        var inspections = 0
        var released = 0
        val special = object : MetricSource {
            override val metrics = setOf(PanelMetric.CpuSystem)
            override fun frames(request: StateFlow<SourceRequest>) = flow<Map<PanelMetric, MetricSample>> {
                inspections++
                try { emit(mapOf(PanelMetric.CpuSystem to MetricSample.permission("Denied"))); awaitCancellation() }
                finally { released++ }
            }
        }
        val others = object : MetricSource {
            override val metrics = PanelMetric.entries.toSet() - special.metrics
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                emit(mapOf(PanelMetric.BatteryLevel to MetricSample.number(50.0, 0)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(
            listOf(special, others), MutableStateFlow(PanelAppearance()),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        assertEquals(0, inspections)
        val first = backgroundScope.launch { monitor.inspect(PanelMetric.CpuSystem).collect() }
        val second = backgroundScope.launch { monitor.inspect(PanelMetric.CpuSystem).collect() }
        runCurrent()
        assertEquals(1, inspections)
        assertEquals(SampleState.PermissionRequired, values.last().readings[PanelMetric.CpuSystem]?.state)
        assertEquals(MetricValue.Number(50.0), values.last().readings[PanelMetric.BatteryLevel]?.value)
        first.cancel(); runCurrent()
        assertEquals(0, released)
        second.cancel(); runCurrent()
        assertEquals(1, released)
        assertFalse(values.last().readings.containsKey(PanelMetric.CpuSystem))
    }

    @Test fun aMissingAccessReachesThePanelAndAGrantRestartsTheSource() = runTest {
        val metric = PanelMetric.DataUsage
        var starts = 0
        var granted = false
        val seen = mutableListOf<NetworkSettings>()
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                seen += request.value.network
                emit(mapOf(metric to if (granted) MetricSample.number(5.0, 0)
                    else MetricSample.missing(Access.UsageAccess, "Needs usage access")))
                awaitCancellation()
            }
        }
        val network = NetworkSettings(dataUsage = NetworkChannel.Mobile, direction = DataDirection.Upload)
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings(network = network)), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        assertEquals(Access.UsageAccess, values.last().readings[metric]?.missingAccess)
        assertEquals(SampleState.PermissionRequired, values.last().readings[metric]?.state)
        // The sensor's channel and direction are what the source is asked for.
        assertEquals(network, seen.single())
        granted = true
        monitor.refreshCapabilities(); runCurrent()
        assertEquals(2, starts)
        assertEquals(MetricValue.Number(5.0), values.last().readings[metric]?.value)
        assertNull(values.last().readings[metric]?.missingAccess)
    }

    @Test fun aRestartedSourceKeepsItsLastReadingThroughWarmup() = runTest {
        val metric = PanelMetric.WifiSignal
        var starts = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                if (starts > 1) {
                    emit(mapOf(metric to MetricSample.waiting("Starting")))
                    delay(300)
                }
                emit(mapOf(metric to MetricSample.number(-50.0 - starts, testScheduler.currentTime)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val states = mutableListOf<SampleState?>()
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it; states += it.readings[metric]?.state } }
        runCurrent()
        assertEquals(MetricValue.Number(-51.0), values.last().readings[metric]?.value)
        states.clear()
        monitor.refreshCapabilities(); runCurrent()
        advanceTimeBy(301); runCurrent()
        assertEquals(2, starts)
        assertEquals(MetricValue.Number(-52.0), values.last().readings[metric]?.value)
        // The access refresh never blanked the bar between the two readings.
        assertTrue(states.none { it == SampleState.Waiting || it == null })
    }

    @Test fun aWarmupThatOutlastsAReadingGivesUpTheCarriedOne() = runTest {
        val metric = PanelMetric.WifiSignal
        var starts = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                emit(mapOf(metric to if (starts == 1) MetricSample.number(-50.0, 0) else MetricSample.waiting("Starting")))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        monitor.refreshCapabilities(); runCurrent()
        assertEquals(SampleState.Ready, values.last().readings[metric]?.state)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(SampleState.Waiting, values.last().readings[metric]?.state)
    }

    @Test fun aChangedNetworkChoiceIsPublishedAtOnceNotAfterTheInterval() = runTest {
        val metric = PanelMetric.NetworkRx
        val events = MutableStateFlow(mapOf(metric to MetricSample.number(10.0, 0).copy(network = NetworkRead(NetworkChannel.All))))
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = events
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings(overrides = mapOf(metric to RefreshRate.Custom(60_000)))),
            MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        events.value = mapOf(metric to MetricSample.number(99.0, 1).copy(network = NetworkRead(NetworkChannel.Mobile)))
        runCurrent()
        assertEquals(MetricValue.Number(99.0), values.last().readings[metric]?.value)
        assertEquals(NetworkChannel.Mobile, values.last().readings[metric]?.network?.channel)
    }

    @Test fun validatesSourceRegistry() {
        val source = unused(emptySet())
        assertThrows(IllegalArgumentException::class.java) {
            CatalogMonitor(listOf(source, source), MutableStateFlow(PanelAppearance()),
                MutableStateFlow(SamplingSettings()), MonotonicClock { 0 }, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        }
    }

    @Test fun aPolledReadingWhoseSuccessorIsLateKeepsItsValueAsStaleUntilTheFreshOneArrives() = runTest {
        val metric = PanelMetric.MemoryAvailable
        val events = MutableStateFlow(mapOf(metric to MetricSample.number(10.0, 0)))
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow { emitAll(events) }
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        // The interval is 2 s; the reading is late once it is older than that plus max(1 s, half an interval).
        assertEquals(3_000L, staleAfterMillis(2_000))
        advanceTimeBy(2_999); runCurrent()
        assertEquals(SampleState.Ready, values.last().readings[metric]?.state)
        advanceTimeBy(1); runCurrent()
        assertEquals(SampleState.Stale, values.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(10.0), values.last().readings[metric]?.value)
        assertEquals(0L, values.last().readings[metric]?.sampledAtMillis)
        events.value = mapOf(metric to MetricSample.number(11.0, 3_500))
        advanceTimeBy(500); runCurrent()
        assertEquals(SampleState.Ready, values.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(11.0), values.last().readings[metric]?.value)
    }

    @Test fun anEventDrivenReadingNeverTurnsStaleBySilence() = runTest {
        val metric = PanelMetric.AmbientTemperature
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                emit(mapOf(metric to MetricSample.number(10.0, 0)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent(); advanceTimeBy(600_000); runCurrent()
        assertEquals(SampleState.Ready, values.last().readings[metric]?.state)
    }

    @Test fun callbackPublicationDeliversTrailingValueAndKeepsStaleAgeButDropsDeniedData() = runTest {
        val metric = PanelMetric.AmbientTemperature
        val events = MutableStateFlow(mapOf(metric to MetricSample.number(10.0, 0)))
        var starts = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow { starts++; emitAll(events) }
        }
        val monitor = CatalogMonitor(
            listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope,
        )
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        advanceTimeBy(100); runCurrent()
        events.value = mapOf(metric to MetricSample.number(20.0, 100))
        runCurrent()
        assertEquals(MetricValue.Number(10.0), values.last().readings[metric]?.value)
        advanceTimeBy(1900); runCurrent()
        assertEquals(MetricValue.Number(20.0), values.last().readings[metric]?.value)
        events.value = mapOf(metric to MetricSample(SampleState.Stale, reason = "Transient"))
        runCurrent(); advanceTimeBy(2000); runCurrent()
        assertEquals(SampleState.Stale, values.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(20.0), values.last().readings[metric]?.value)
        assertEquals(100L, values.last().readings[metric]?.sampledAtMillis)
        events.value = mapOf(metric to MetricSample.permission("Revoked"))
        runCurrent(); advanceTimeBy(2000); runCurrent()
        assertNull(values.last().readings[metric]?.value)
        assertNull(values.last().readings[metric]?.sampledAtMillis)
        assertEquals(1, starts)
    }

    @Test fun unexpectedSourceExceptionIsIsolated() = runTest {
        val metric = PanelMetric.CpuSystem
        val broken = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> = flow {
                throw IllegalStateException("Synthetic failure")
            }
        }
        val good = object : MetricSource {
            override val metrics = PanelMetric.entries.toSet() - metric
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                emit(mapOf(PanelMetric.BatteryLevel to MetricSample.number(75.0, 0)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(listOf(broken, good),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric, PanelMetric.BatteryLevel))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val values = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { values += it } }
        runCurrent()
        assertEquals(SampleState.Unavailable, values.last().readings[metric]?.state)
        assertEquals(MetricValue.Number(75.0), values.last().readings[PanelMetric.BatteryLevel]?.value)
    }

    @Test fun aDetailWithoutPreviewDoesNotAcquireOtherEnabledRows() = runTest {
        var unrelatedStarts = 0
        val metric = PanelMetric.Clock
        val detail = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                emit(mapOf(metric to MetricSample.number(1.0, 0)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(listOf(detail, unused(detail.metrics) { unrelatedStarts++ }),
            MutableStateFlow(PanelAppearance()), MutableStateFlow(SamplingSettings()),
            MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val samples = mutableListOf<MetricSample>()
        val lease = backgroundScope.launch { monitor.inspect(metric).collect { samples += it } }
        runCurrent()
        assertEquals(MetricValue.Number(1.0), samples.last().value)
        assertEquals(0, unrelatedStarts)
        lease.cancel(); runCurrent()
    }

    @Test fun methodChangesReachTheSourceWithoutRestartingUnrelatedSources() = runTest {
        val metric = PanelMetric.CpuSystem
        val requests = mutableListOf<SourceRequest>()
        var starts = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                request.collect {
                    requests += it
                    emit(mapOf(metric to MetricSample.waiting("Method").copy(cpuMethod = it.cpuMethod)))
                }
            }
        }
        val settings = MutableStateFlow(SamplingSettings())
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), MutableStateFlow(PanelAppearance()),
            settings, MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val values = mutableListOf<MetricSample>()
        backgroundScope.launch { monitor.inspect(metric).collect { values += it } }
        runCurrent()
        settings.value = settings.value.copy(cpuMethod = CpuMethod.IdleEstimate)
        runCurrent()
        assertEquals(CpuMethod.IdleEstimate, requests.last().cpuMethod)
        assertEquals(10_100L, requests.last().intervals[metric])
        assertEquals(CpuMethod.IdleEstimate, values.last().cpuMethod)
        assertEquals(1, starts)
    }

    @Test fun changingCpuUnitsCannotRetainThePreviousMethodsValueOrSampleAge() = runTest {
        val metric = PanelMetric.CpuSystem
        val events = MutableStateFlow(MetricSample.number(25.0, 0).copy(cpuMethod = CpuMethod.SchedulerEstimate))
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = events.map { mapOf(metric to it) }
        }
        val settings = MutableStateFlow(SamplingSettings(cpuMethod = CpuMethod.SchedulerEstimate))
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), MutableStateFlow(PanelAppearance()),
            settings, MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val samples = mutableListOf<MetricSample>()
        backgroundScope.launch { monitor.inspect(metric).collect { samples += it } }
        runCurrent()
        assertEquals(MetricValue.Number(25.0), samples.last().value)
        settings.value = settings.value.copy(cpuMethod = CpuMethod.LoadAverage)
        runCurrent()
        assertEquals(CpuMethod.LoadAverage, samples.last().cpuMethod)
        assertNull(samples.last().value)
        assertNull(samples.last().sampledAtMillis)
        events.value = MetricSample.waiting("New load source").copy(cpuMethod = CpuMethod.LoadAverage)
        runCurrent()
        assertNull(samples.last().sampledAtMillis)
        events.value = MetricSample.number(2.0, 1000).copy(cpuMethod = CpuMethod.LoadAverage)
        runCurrent()
        assertEquals(MetricValue.Number(2.0), samples.last().value)
    }

    @Test fun changingMemoryMethodCannotRetainPreviousValueOrAgeOnFailure() = runTest {
        val metric = PanelMetric.MemoryAvailable
        val events = MutableStateFlow(MetricSample.number(256.0, 0).copy(memoryMethod = MemoryMethod.Android))
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = events.map { mapOf(metric to it) }
        }
        val settings = MutableStateFlow(SamplingSettings())
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), MutableStateFlow(PanelAppearance()),
            settings, MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val samples = mutableListOf<MetricSample>()
        backgroundScope.launch { monitor.inspect(metric).collect { samples += it } }
        runCurrent()
        assertEquals(MetricValue.Number(256.0), samples.last().value)
        settings.value = settings.value.copy(memoryMethod = MemoryMethod.FreeCached)
        runCurrent()
        assertEquals(MemoryMethod.FreeCached, samples.last().memoryMethod)
        assertNull(samples.last().value)
        assertNull(samples.last().sampledAtMillis)
        events.value = MetricSample(SampleState.Stale, reason = "read failed", memoryMethod = MemoryMethod.FreeCached)
        runCurrent()
        assertNull(samples.last().value)
        assertNull(samples.last().sampledAtMillis)
    }

    @Test fun aNewClockFormatIsPublishedWithoutWaitingForTheInterval() = runTest {
        val metric = PanelMetric.Clock
        val settings = MutableStateFlow(SamplingSettings(clockPattern = "HH:mm", overrides = mapOf(PanelMetric.Clock to RefreshRate.Custom(60_000))))
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = request.map {
                mapOf(metric to MetricSample(SampleState.Ready, MetricValue.Clock(0, it.clockPattern, it.clockPattern),
                    sampledAtMillis = testScheduler.currentTime))
            }.distinctUntilChanged()
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)), MutableStateFlow(PanelAppearance()),
            settings, MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val samples = mutableListOf<MetricSample>()
        backgroundScope.launch { monitor.inspect(metric).collect { samples += it } }
        runCurrent()
        assertEquals("HH:mm", (samples.last().value as MetricValue.Clock).pattern)
        advanceTimeBy(1_000)
        settings.value = settings.value.copy(clockPattern = "h:mm a")
        runCurrent()
        assertEquals("h:mm a", (samples.last().value as MetricValue.Clock).pattern)
    }

    @Test fun screenPauseStopsSourcesAndPreservesReadingsAndHistoryThroughWarmup() = runTest {
        val metric = PanelMetric.CpuHeadroom
        var starts = 0
        var stops = 0
        val source = object : MetricSource {
            override val metrics = setOf(metric)
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                val generation = ++starts
                try {
                    emit(mapOf(metric to MetricSample.waiting("Warming up")))
                    kotlinx.coroutines.delay(300)
                    emit(mapOf(metric to MetricSample.number(40.0 + generation, testScheduler.currentTime)))
                    awaitCancellation()
                } finally { stops++ }
            }
        }
        val monitor = CatalogMonitor(listOf(source, unused(source.metrics)),
            MutableStateFlow(PanelAppearance(visibleMetrics = setOf(metric), charts = listOf(ChartLane(ChartSource.History(metric))),
                amounts = mapOf(metric to AmountShown.Used))),
            MutableStateFlow(SamplingSettings()), MonotonicClock { testScheduler.currentTime }, backgroundScope)
        val snapshots = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { snapshots += it } }
        runCurrent(); advanceTimeBy(1_200); runCurrent()
        val before = snapshots.last()
        assertEquals(MetricValue.Number(59.0), before.readings[metric]?.value)
        assertTrue(before.histories.values.singleOrNull().orEmpty().isNotEmpty())
        monitor.setInteractive(false); runCurrent()
        assertEquals(1, stops)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, starts)
        assertEquals(before, snapshots.last())
        monitor.setInteractive(true); runCurrent()
        assertEquals(2, starts)
        assertEquals(before.readings, snapshots.last().readings)
        assertEquals(before.histories.values.singleOrNull().orEmpty(), snapshots.last().histories.values.singleOrNull().orEmpty())
        advanceTimeBy(300); runCurrent()
        assertEquals(MetricValue.Number(58.0), snapshots.last().readings[metric]?.value)
        assertEquals(before.histories.values.singleOrNull().orEmpty().size, snapshots.last().histories.values.singleOrNull().orEmpty().size)
        advanceTimeBy(700); runCurrent()
        assertEquals(before.histories.values.singleOrNull().orEmpty().size + 1, snapshots.last().histories.values.singleOrNull().orEmpty().size)
    }

    private fun unused(exclude: Set<PanelMetric>, onStart: () -> Unit = {}) = object : MetricSource {
        override val metrics = PanelMetric.entries.toSet() - exclude
        override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> =
            flow { onStart(); error("A hidden source must not be acquired") }
    }
}
