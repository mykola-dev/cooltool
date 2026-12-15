package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class SamplingSettingsTest {
    @Test fun globalDefaultAndCustomAreIndependent() {
        val settings = SamplingSettings(globalMillis = 1_000, overrides = mapOf(
            PanelMetric.MemoryAvailable to RefreshRate.Global,
            PanelMetric.WifiSignal to RefreshRate.Custom(5_000),
        ))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.MemoryAvailable))
        assertEquals(5_000, settings.effectiveMillis(PanelMetric.WifiSignal))
        // Every sensor follows the global interval until it gets its own.
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.StorageAvailable))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.BatteryCurrent))
        val changed = settings.copy(globalMillis = 10_000)
        assertEquals(10_000, changed.effectiveMillis(PanelMetric.MemoryAvailable))
        assertEquals(5_000, changed.effectiveMillis(PanelMetric.WifiSignal))
        assertEquals(10_000, changed.effectiveMillis(PanelMetric.MemoryTotal))
    }
    @Test fun enforcesHardwareFloorAndValidatesStoredOptions() {
        val settings = SamplingSettings(overrides = mapOf(
            PanelMetric.Clock to RefreshRate.Custom(250),
            PanelMetric.BatteryCurrent to RefreshRate.Custom(250),
            PanelMetric.GnssSatellites to RefreshRate.Custom(250),
        ))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.Clock))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.BatteryCurrent))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.GnssSatellites))
        // The clock follows its interval; a format without seconds only suggests 30 s.
        assertEquals(1_000, settings.copy(clockPattern = "HH:mm").effectiveMillis(PanelMetric.Clock))
        val minutes = settings.withClockCadence(showsSeconds = false)
        assertEquals(RefreshRate.Custom(ClockMinuteMillis), minutes.selection(PanelMetric.Clock))
        assertEquals(RefreshRate.Global, minutes.withClockCadence(showsSeconds = true).selection(PanelMetric.Clock))
        assertEquals(RefreshRate.Custom(250), minutes.selection(PanelMetric.BatteryCurrent))
        assertThrows(IllegalArgumentException::class.java) { RefreshRate.Custom(0) }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(globalMillis = 0) }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(cpuPolicy = "../cpu0") }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(storageVolume = "/sdcard") }
    }
    @Test fun catalogIsCompleteAndUsesStableUniqueIds() {
        assertEquals(PanelMetric.entries.toSet(), MetricCatalog.descriptors.map { it.metric }.toSet())
        assertEquals(PanelMetric.entries.size, PanelMetric.entries.map { it.storageKey }.distinct().size)
        assertNotEquals(MetricCatalog[PanelMetric.CpuSystem].scope, MetricCatalog[PanelMetric.CpuProcess].scope)
    }

    private val process = CustomSensor(title = "Load", shortLabel = "LA", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = "([0-9.]+)"),
        binding = CustomBinding(CustomSourceKind.Process, "uptime"))
    private fun custom(kind: CustomSourceKind, location: String) = CustomSensor(title = "Other", shortLabel = "OT",
        unit = MetricUnit.Scalar, recipe = CustomRecipe(sourceKind = kind, pattern = "([0-9.]+)"),
        binding = CustomBinding(kind, location))

    @Test fun processIntervalMembersAreSensorsThatStartAProgram() {
        val registry = SensorRegistry(listOf(process, custom(CustomSourceKind.Attribute, "/proc/uptime"),
            custom(CustomSourceKind.Http, "https://example.com/a")))
        val members = registry.ids.filter { registry[it].runsPrograms }.toSet()
        assertEquals(setOf(PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature,
            process.id), members)
        // File reads through Shell Link (CPU usage, disk), HTTP, attribute and document sources keep their own intervals.
        assertFalse(MetricCatalog[PanelMetric.CpuSystem].runsPrograms)
        assertFalse(MetricCatalog[PanelMetric.DiskRead].runsPrograms)
        assertFalse(MetricCatalog[PanelMetric.DiskWrite].runsPrograms)
        assertFalse(registry[registry.customSensors[1].id].runsPrograms)
        assertFalse(registry[registry.customSensors[2].id].runsPrograms)
    }

    @Test fun membersFollowTheProcessIntervalAndIgnoreOverrides() {
        val registry = SensorRegistry(listOf(process))
        val settings = SamplingSettings(globalMillis = 1_000, processMillis = 30_000, overrides = mapOf(
            process.id to RefreshRate.Custom(1_000), PanelMetric.CpuTemperature to RefreshRate.Custom(2_000),
            PanelMetric.GpuTemperature to RefreshRate.Recommended,
        ))
        assertEquals(30_000, settings.effectiveMillis(process.id, registry))
        assertEquals(30_000, settings.effectiveMillis(PanelMetric.CpuTemperature, registry))
        assertEquals(30_000, settings.effectiveMillis(PanelMetric.GpuTemperature, registry))
        assertEquals(30_000, settings.effectiveMillis(PanelMetric.SkinTemperature, registry))
        // The stored override stays; it is only not used.
        assertEquals(RefreshRate.Custom(2_000), settings.selection(PanelMetric.CpuTemperature))
        // Non-members are unaffected by it.
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.MemoryAvailable, registry))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.CpuSystem, registry))
        assertEquals(1_000, settings.effectiveMillis(PanelMetric.DiskRead, registry))
    }

    @Test fun processIntervalDefaultsToTenSecondsAndNeverGoesBelowFive() {
        assertEquals(10_000, SamplingSettings().processMillis)
        assertEquals(10_000, SamplingSettings().effectiveMillis(PanelMetric.CpuTemperature))
        assertEquals(5_000, SamplingSettings(processMillis = 5_000).effectiveMillis(PanelMetric.SkinTemperature))
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(processMillis = 4_999) }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(processMillis = MaxIntervalMillis + 1) }
        SamplingSettings(processMillis = MaxIntervalMillis)
    }

    @Test fun processPresetsNoLongerCarryTheirOwnInterval() {
        val content = ProfileContent().withCustomPresets(listOf(CustomPresets.DisplayRefreshRate))
        assertTrue(content.sampling.overrides.isEmpty())
        assertEquals(10_000, content.sampling.effectiveMillis(
            content.appearance.registry.customSensors.single().id, content.appearance.registry))
    }
}
