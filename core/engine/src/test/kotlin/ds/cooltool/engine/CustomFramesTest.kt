package ds.cooltool.engine

import ds.cooltool.access.Access
import ds.cooltool.metrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CustomFramesTest {
    private fun sensor(name: String = "Test") = CustomSensor(title = name, shortLabel = "X", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(pattern = "([0-9.]+)"), binding = CustomBinding(CustomSourceKind.Attribute, "/proc/uptime"))

    private fun web(name: String = "Web") = CustomSensor(title = name, shortLabel = "W", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(sourceKind = CustomSourceKind.Http, pattern = "([0-9.]+)"),
        binding = CustomBinding(CustomSourceKind.Http, "https://example.org/value"))

    private fun TestScope.frames(demand: Flow<List<CustomDemand>>, reader: CustomAcquisition?) =
        customFrames(demand, reader, MonotonicClock { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))

    @Test fun eachSensorTicksOnItsOwnGridAndIsReadIndependently() = runTest {
        val a = sensor("A"); val b = sensor("B")
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000), CustomDemand(b, 5000)))
        val calls = mutableListOf<Pair<PanelMetric, Long>>()
        val reader = CustomAcquisition {
            calls += it.id to testScheduler.currentTime
            delay(250)
            MetricSample.number(5.0, testScheduler.currentTime)
        }
        val seen = mutableListOf<Map<PanelMetric, MetricSample>>()
        val job = backgroundScope.launch { frames(demand, reader).collect { seen += it } }
        runCurrent(); advanceTimeBy(5500); runCurrent()
        assertEquals(listOf(0L, 1000L, 2000L, 3000L, 4000L, 5000L), calls.filter { it.first == a.id }.map { it.second })
        assertEquals(listOf(0L, 5000L), calls.filter { it.first == b.id }.map { it.second })
        assertTrue(seen.last().values.all { it.sampledAtMillis != null })
        demand.value = emptyList(); runCurrent()
        advanceTimeBy(1000); runCurrent()
        assertTrue(seen.last().isEmpty())
        val stopped = calls.size
        advanceTimeBy(50_000); runCurrent()
        assertEquals(stopped, calls.size)
        job.cancel()
    }

    @Test fun aSlowSensorNeverDelaysAFastOne() = runTest {
        val slow = sensor("Slow"); val fast = sensor("Fast")
        val demand = MutableStateFlow(listOf(CustomDemand(slow, 1000), CustomDemand(fast, 1000)))
        val fastReads = mutableListOf<Long>()
        var slowReads = 0
        val reader = CustomAcquisition {
            if (it.id == slow.id) { slowReads++; awaitCancellation() }
            fastReads += testScheduler.currentTime
            MetricSample.number(1.0, testScheduler.currentTime)
        }
        val latest = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(demand, reader).collect { latest += it } }
        runCurrent(); advanceTimeBy(5000); runCurrent()
        assertEquals(listOf(0L, 1000L, 2000L, 3000L, 4000L, 5000L), fastReads)
        assertEquals(1, slowReads)
        assertEquals(SampleState.Ready, latest.last().getValue(fast.id).state)
        assertEquals(SampleState.Waiting, latest.last().getValue(slow.id).state)
    }

    @Test fun noSecondReadStartsWhileOneIsInFlightAndALateResultWaitsForTheNextTick() = runTest {
        val a = sensor()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000)))
        val starts = mutableListOf<Long>()
        var running = 0
        var concurrent = 0
        val reader = CustomAcquisition {
            starts += testScheduler.currentTime
            concurrent = maxOf(concurrent, ++running)
            try { delay(2500) } finally { running-- }
            MetricSample.number(7.0, testScheduler.currentTime)
        }
        val latest = mutableListOf<MetricSample>()
        backgroundScope.launch { frames(demand, reader).collect { map -> map[a.id]?.let { latest += it } } }
        runCurrent()
        advanceTimeBy(2400); runCurrent()
        // The ticks at 1000 and 2000 were skipped, not queued.
        assertEquals(listOf(0L), starts)
        assertNotEquals(SampleState.Ready, latest.last().state)
        advanceTimeBy(100); runCurrent()
        // The late result is published at once (2500) ...
        assertEquals(SampleState.Ready, latest.last().state)
        assertEquals(2500L, latest.last().sampledAtMillis)
        assertEquals(listOf(0L), starts)
        // ... and the next read waits for the next grid tick instead of starting immediately.
        advanceTimeBy(499); runCurrent()
        assertEquals(listOf(0L), starts)
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(0L, 3000L), starts)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, concurrent)
    }

    @Test fun aLateReadPublishesTheLastValueAsStaleAndTheFreshOneAsReady() = runTest {
        val a = sensor()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000)))
        var slow = false
        val reader = CustomAcquisition {
            if (slow) delay(3500)
            MetricSample.number(3.0, testScheduler.currentTime)
        }
        val seen = mutableListOf<MetricSample>()
        backgroundScope.launch { frames(demand, reader).collect { map -> map[a.id]?.let { seen += it } } }
        runCurrent(); slow = true
        assertEquals(SampleState.Ready, seen.last().state)
        advanceTimeBy(1000); runCurrent()
        // The read started at 1000 is still running at its due tick (2000): the last value stays, as Stale.
        advanceTimeBy(999); runCurrent()
        assertEquals(SampleState.Ready, seen.last().state)
        advanceTimeBy(1); runCurrent()
        assertEquals(SampleState.Stale, seen.last().state)
        assertEquals(MetricValue.Number(3.0), seen.last().value)
        assertEquals(0L, seen.last().sampledAtMillis)
        advanceTimeBy(1400); runCurrent()
        assertEquals(SampleState.Stale, seen.last().state)
        advanceTimeBy(1100); runCurrent()
        // The late result (4500) makes it Ready again.
        assertEquals(SampleState.Ready, seen.last().state)
        assertEquals(4500L, seen.last().sampledAtMillis)
    }

    @Test fun anErrorStaysAnErrorAndAReadWithoutAValueNeverTurnsStale() = runTest {
        val a = sensor(); val b = web()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000), CustomDemand(b, 10_000)))
        val reader = CustomAcquisition {
            if (it.id == a.id) MetricSample.unavailable("No match", Brief.NoMatch) else awaitCancellation()
        }
        val latest = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(demand, reader).collect { latest += it } }
        runCurrent(); advanceTimeBy(30_000); runCurrent()
        assertEquals(SampleState.Unavailable, latest.last().getValue(a.id).state)
        assertEquals(Brief.NoMatch, latest.last().getValue(a.id).brief)
        assertEquals(SampleState.Waiting, latest.last().getValue(b.id).state)
    }

    @Test fun eachSourceKindHasItsOwnTotalTimeout() = runTest {
        val file = sensor("File"); val http = web()
        val demand = MutableStateFlow(listOf(CustomDemand(file, 1000), CustomDemand(http, 10_000)))
        val reader = CustomAcquisition { awaitCancellation() }
        val latest = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(demand, reader).collect { latest += it } }
        runCurrent()
        advanceTimeBy(11_999); runCurrent()
        assertEquals(SampleState.Waiting, latest.last().getValue(file.id).state)
        advanceTimeBy(1); runCurrent()
        // 10 s for File plus the engine's 2 s margin.
        val timedOut = latest.last().getValue(file.id)
        assertEquals(SampleState.Unavailable, timedOut.state)
        assertEquals(Brief.Timeout, timedOut.brief)
        assertEquals(SampleState.Waiting, latest.last().getValue(http.id).state)
        advanceTimeBy(49_999); runCurrent()
        assertEquals(SampleState.Waiting, latest.last().getValue(http.id).state)
        advanceTimeBy(1); runCurrent()
        // 60 s for HTTP plus the margin.
        assertEquals(Brief.Timeout, latest.last().getValue(http.id).brief)
        assertEquals(60_000L, CustomSourceKind.Http.timeoutMillis)
        assertEquals(10_000L, CustomSourceKind.Process.timeoutMillis)
        assertEquals(10_000L, CustomSourceKind.Document.timeoutMillis)
        assertEquals(10_000L, CustomSourceKind.Attribute.timeoutMillis)
    }

    @Test fun cancellingOneSensorsLoopLeavesTheOthersRunning() = runTest {
        val a = sensor("A"); val b = sensor("B")
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000), CustomDemand(b, 1000)))
        var aCancelled = false
        val calls = mutableListOf<Pair<PanelMetric, Long>>()
        val reader = CustomAcquisition {
            calls += it.id to testScheduler.currentTime
            if (it.id == a.id) try { awaitCancellation() } catch (error: CancellationException) { aCancelled = true; throw error }
            MetricSample.number(1.0, testScheduler.currentTime)
        }
        val latest = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(demand, reader).collect { latest += it } }
        runCurrent(); advanceTimeBy(2000); runCurrent()
        demand.value = listOf(CustomDemand(b, 1000)); runCurrent()
        assertTrue(aCancelled)
        assertFalse(a.id in latest.last())
        val before = calls.count { it.first == b.id }
        advanceTimeBy(3000); runCurrent()
        assertEquals(before + 3, calls.count { it.first == b.id })
        assertEquals(SampleState.Ready, latest.last().getValue(b.id).state)
    }

    @Test fun changingOneDefinitionRestartsOnlyThatSensorsLoop() = runTest {
        val a = sensor("A"); val b = sensor("B")
        val demand = MutableStateFlow(listOf(CustomDemand(a, 10_000), CustomDemand(b, 10_000)))
        val calls = mutableListOf<Pair<PanelMetric, Long>>()
        val reader = CustomAcquisition {
            calls += it.id to testScheduler.currentTime
            MetricSample.number(1.0, testScheduler.currentTime)
        }
        backgroundScope.launch { frames(demand, reader).collect() }
        runCurrent(); advanceTimeBy(3000); runCurrent()
        val changed = a.copy(recipe = a.recipe!!.copy(formula = "x/2"))
        demand.value = listOf(CustomDemand(changed, 10_000), CustomDemand(b, 10_000)); runCurrent()
        // A reads again at once; B keeps its own grid (its next tick is at 10 s).
        assertEquals(listOf(a.id to 0L, b.id to 0L, a.id to 3000L), calls)
        // A display-only edit restarts nothing.
        demand.value = listOf(CustomDemand(changed.copy(title = "Renamed"), 10_000), CustomDemand(b, 10_000)); runCurrent()
        assertEquals(3, calls.size)
        advanceTimeBy(7000); runCurrent()
        assertEquals(listOf(b.id to 10_000L), calls.drop(3).filter { it.first == b.id })
    }

    @Test fun anIntervalChangeRegridsTheSensorWithoutRestartingIt() = runTest {
        val a = web()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 3_600_000)))
        val starts = mutableListOf<Long>()
        val reader = CustomAcquisition {
            starts += testScheduler.currentTime
            MetricSample.number(1.0, testScheduler.currentTime)
        }
        backgroundScope.launch { frames(demand, reader).collect() }
        runCurrent(); advanceTimeBy(25_000); runCurrent()
        assertEquals(listOf(0L), starts)
        demand.value = listOf(CustomDemand(a, 10_000)); runCurrent()
        // The next tick of the new 10 s grid (anchored at the start) is 30 s.
        advanceTimeBy(4_999); runCurrent()
        assertEquals(listOf(0L), starts)
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(0L, 30_000L), starts)
    }

    @Test fun failuresBackOffPermissionNeedsExplicitRetryAndUnboundNeverReads() = runTest {
        val a = sensor()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000)))
        var calls = 0
        var denied = false
        val reader = CustomAcquisition {
            calls++
            if (denied) MetricSample.permission("Revoked") else MetricSample.unavailable("No match", Brief.NoMatch)
        }
        backgroundScope.launch { frames(demand, reader).collect() }
        runCurrent(); assertEquals(1, calls)
        advanceTimeBy(4999); runCurrent(); assertEquals(1, calls)
        advanceTimeBy(1); runCurrent(); assertEquals(2, calls)
        advanceTimeBy(9999); runCurrent(); assertEquals(2, calls)
        denied = true
        advanceTimeBy(1); runCurrent(); assertEquals(3, calls)
        advanceTimeBy(200_000); runCurrent(); assertEquals(3, calls)
        demand.value = listOf(CustomDemand(a, 1000, retryRevision = 1)); runCurrent()
        assertEquals(4, calls)
        demand.value = listOf(CustomDemand(a.copy(binding = null), 1000)); runCurrent()
        advanceTimeBy(60_000); runCurrent(); assertEquals(4, calls)
    }

    @Test fun shellLinkWaitsKeepRetryingBecauseTheHelperCanStartOnItsOwn() = runTest {
        val a = sensor()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 1000)))
        var calls = 0
        val reader = CustomAcquisition { calls++; shellLinkRequired() }
        backgroundScope.launch { frames(demand, reader).collect() }
        runCurrent(); advanceTimeBy(5000); runCurrent()
        assertEquals(2, calls)
    }

    @Test fun everyFailureCarriesABrief() = runTest {
        val unbound = sensor("Unbound").copy(binding = null)
        val broken = sensor("Broken"); val missing = sensor("Missing")
        val demand = MutableStateFlow(listOf(CustomDemand(unbound, 1000), CustomDemand(broken, 1000)))
        val reader = CustomAcquisition { error("boom") }
        val latest = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(demand, reader).collect { latest += it } }
        runCurrent()
        assertEquals(Brief.Unbound, latest.last().getValue(unbound.id).brief)
        assertEquals(Brief.IoError, latest.last().getValue(broken.id).brief)
        // Without a reader at all, the sensor says so instead of waiting forever.
        val none = mutableListOf<Map<PanelMetric, MetricSample>>()
        backgroundScope.launch { frames(MutableStateFlow(listOf(CustomDemand(missing, 1000))), null).collect { none += it } }
        runCurrent()
        assertEquals(Brief.Unsupported, none.last().getValue(missing.id).brief)
    }

    @Test fun aMissingShellLinkIsRetriedByItselfButAnyOtherMissingAccessWaitsForTheUser() = runTest {
        suspend fun readsAfter(missing: MetricSample): Int {
            var calls = 0
            val job = backgroundScope.launch {
                frames(MutableStateFlow(listOf(CustomDemand(sensor(), 1000))), CustomAcquisition { calls++; missing }).collect()
            }
            runCurrent(); advanceTimeBy(120_000); runCurrent()
            job.cancel()
            return calls
        }
        assertTrue(readsAfter(shellLinkRequired()) > 3)
        assertEquals(1, readsAfter(MetricSample.missing(Access.UsageAccess, "Needs usage access")))
    }

    @Test fun definitionChangesResetAgeAndHistoryButAppearanceDoesNotRead() = runTest {
        val a = sensor()
        val demand = MutableStateFlow(listOf(CustomDemand(a, 5000)))
        var latest = emptyMap<PanelMetric, MetricSample>()
        var reads = 0
        backgroundScope.launch {
            frames(demand, CustomAcquisition {
                reads++
                delay(100)
                MetricSample.number(2.0, testScheduler.currentTime)
            }).collect { latest = it }
        }
        runCurrent(); advanceTimeBy(100); runCurrent()
        val history = PanelHistory()
        history.update(a.id, latest, 100)
        val changed = a.copy(recipe = a.recipe!!.copy(formula = "x/2"))
        demand.value = listOf(CustomDemand(changed, 5000)); runCurrent()
        assertNull(latest[a.id]?.sampledAtMillis)
        assertTrue(history.update(a.id, latest, 100).all { it.value == null })
        advanceTimeBy(100); runCurrent()
        assertEquals(2, reads)
        assertEquals(changed.readIdentity(), latest[a.id]?.customDefinition)
        assertEquals(200L, latest[a.id]?.sampledAtMillis)
    }
}
