package ds.cooltool.engine

import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CustomSensorFoundationTest {
    @Test fun customCatalogReadsUnplacedSensorsButSwitchOffAlsoStopsDetailDemand() = runTest {
        val sensor = CustomSensor(title = "Test", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "([0-9.]+)"),
            binding = CustomBinding(CustomSourceKind.Attribute, "/proc/uptime"))
        val style = MutableStateFlow(PanelAppearance(registry = SensorRegistry(listOf(sensor)),
            visibleMetrics = emptySet(), disabledMetrics = PanelMetric.entries.toSet()))
        var calls = 0
        val source = object : MetricSource {
            override val metrics = PanelMetric.entries.toSet()
            override fun frames(request: StateFlow<SourceRequest>) = flow<Map<PanelMetric, MetricSample>> {
                fail("Disabled built-ins must not start")
            }
        }
        val monitor = CatalogMonitor(listOf(source), style, MutableStateFlow(SamplingSettings()),
            MonotonicClock { testScheduler.currentTime }, backgroundScope,
            CustomAcquisition { calls++; MetricSample.number(7.0, testScheduler.currentTime) },
            customDispatcher = StandardTestDispatcher(testScheduler))
        val snapshots = mutableListOf<PanelSnapshot>()
        val list = backgroundScope.launch { monitor.catalog.collect { snapshots += it } }
        val details = backgroundScope.launch { monitor.inspect(sensor.id).collect() }
        runCurrent()
        assertEquals(1, calls)
        assertEquals(MetricValue.Number(7.0), snapshots.last().readings[sensor.id]?.value)
        style.value = style.value.withSensorEnabled(sensor.id, false)
        runCurrent(); advanceTimeBy(5000); runCurrent()
        assertEquals(1, calls)
        assertFalse(sensor.id in snapshots.last().readings)
        style.value = style.value.withSensorEnabled(sensor.id, true)
        runCurrent(); assertEquals(2, calls)
        list.cancel(); details.cancel(); runCurrent()
        advanceTimeBy(5000); runCurrent(); assertEquals(2, calls)
    }

    @Test fun metadataOnlyDemandNeverStartsAProviderAndDeleteClearsItsSnapshotAndHistory() = runTest {
        val sensor = CustomSensor(title = "OEM", shortLabel = "X", unit = MetricUnit.Milliamps)
        val content = ProfileContent().addCustomSensor(sensor).let {
            it.copy(appearance = it.appearance.copy(visibleMetrics = setOf(sensor.id),
                gauges = setOf(sensor.id), charts = listOf(ChartLane(ChartSource.History(sensor.id)))))
        }
        val style = MutableStateFlow(content.appearance)
        var starts = 0
        val source = object : MetricSource {
            override val metrics = PanelMetric.entries.toSet()
            override fun frames(request: StateFlow<SourceRequest>) = flow {
                starts++
                assertFalse(request.value.intervals.keys.any { it.isCustom })
                emit(mapOf(PanelMetric.BatteryLevel to MetricSample.number(50.0, 0)))
                awaitCancellation()
            }
        }
        val monitor = CatalogMonitor(listOf(source), style, MutableStateFlow(SamplingSettings()),
            MonotonicClock { testScheduler.currentTime }, backgroundScope,
            customDispatcher = StandardTestDispatcher(testScheduler))
        val snapshots = mutableListOf<PanelSnapshot>()
        backgroundScope.launch { monitor.panel.collect { snapshots += it } }
        runCurrent()
        val sample = snapshots.last().readings.getValue(sensor.id)
        assertEquals(0, starts)
        assertEquals(SampleState.Unavailable, sample.state)
        assertNull(sample.value)
        assertNull(sample.sampledAtMillis)
        assertTrue(snapshots.last().histories.values.singleOrNull().orEmpty().none { it.value != null })
        style.value = content.deleteCustomSensor(sensor.id).appearance
        runCurrent()
        assertFalse(sensor.id in snapshots.last().readings)
        assertNull(snapshots.last().histories.keys.singleOrNull())
        assertTrue(snapshots.last().histories.values.singleOrNull().orEmpty().isEmpty())
        assertEquals(1, starts)
    }

    @Test fun duplicateSharesTheLibraryAndImportHidesOnlyNewSensors() = runTest {
        val sensor = CustomSensor(title = "OEM", shortLabel = "X", unit = MetricUnit.Milliamps)
        val content = ProfileContent().addCustomSensor(sensor).let {
            it.copy(appearance = it.appearance.copy(visibleMetrics = setOf(sensor.id), charts = listOf(ChartLane(ChartSource.History(sensor.id)))))
        }
        val store = object : ProfileStore {
            override val profiles = MutableStateFlow(ProfileCollection("one",
                listOf(PanelProfile("one", "Everyday", content = content))))
            override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection {
                profiles.value = change(profiles.value).withSharedLibrary(profiles.value)
                return profiles.value
            }
        }
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        controller.duplicate("one", "Copy")
        runCurrent()
        val duplicate = store.profiles.value.profiles.last()
        assertEquals(listOf(sensor), duplicate.content.appearance.registry.customSensors)
        assertEquals(sensor.id, duplicate.content.appearance.historyMetrics.firstOrNull())
        assertEquals("one", store.profiles.value.activeId)
        // The import carries a changed copy of the known sensor and one new sensor, both placed.
        val newcomer = CustomSensor(title = "New", shortLabel = "N", unit = MetricUnit.Milliamps)
        val incoming = content.addCustomSensor(newcomer).let {
            it.copy(appearance = it.appearance.withCustomDefinition(sensor.copy(title = "Changed"), null)
                .copy(visibleMetrics = setOf(sensor.id, newcomer.id)))
        }
        controller.importDocument { ProfileCodec.Import("Imported", incoming) }
        runCurrent()
        assertEquals(2, store.profiles.value.profiles.size)
        controller.confirmImport()
        runCurrent()
        val imported = store.profiles.value.profiles.last().content.appearance
        assertEquals(listOf(sensor.id, newcomer.id), imported.registry.customSensors.map { it.id })
        assertEquals("OEM", imported.registry.customSensors.first().title)
        assertTrue(sensor.id in imported.visibleMetrics)
        assertFalse(newcomer.id in imported.requestedMetrics)
        assertTrue(store.profiles.value.profiles.all { newcomer.id in it.content.appearance.registry })
        assertEquals("one", store.profiles.value.activeId)
        assertEquals(content.appearance.visibleMetrics, store.profiles.value.active.content.appearance.visibleMetrics)
    }
}
