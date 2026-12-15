package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfilesControllerTest {
    private class Store(content: ProfileContent = ProfileContent()) : ProfileStore {
        override val profiles = MutableStateFlow(ProfileCollection("first",
            listOf(PanelProfile("first", "Everyday", content = content))))
        var fail = false
        override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection {
            if (fail) throw IOException("Injected write failure")
            profiles.value = change(profiles.value).withSharedLibrary(profiles.value)
            return profiles.value
        }
    }

    @Test fun importsRequireConfirmationAndStayInactiveWithFreshIds() = runTest {
        val store = Store()
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        val original = store.profiles.value
        controller.importDocument { ProfileCodec.Import("Everyday", ProfileContent()) }
        runCurrent()
        assertEquals(original, store.profiles.value)
        controller.cancelImport()
        assertEquals(original, store.profiles.value)
        controller.importDocument { ProfileCodec.Import("Everyday", ProfileContent()) }
        runCurrent()
        controller.confirmImport()
        runCurrent()
        val imported = store.profiles.value.profiles.last()
        assertEquals("Everyday2", imported.name)
        assertNotEquals("first", imported.id)
        assertEquals("first", store.profiles.value.activeId)
        controller.select(imported.id)
        runCurrent()
        assertEquals(imported.id, store.profiles.value.activeId)
        controller.undo()
        runCurrent()
        assertEquals("first", store.profiles.value.activeId)
    }

    @Test fun importPreservesNamesAndNumbersRepeatedCollisionsWithinTheNameLimit() = runTest {
        val store = Store()
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        val originalName = "П".repeat(80)
        repeat(3) { index ->
            controller.importDocument { ProfileCodec.Import(originalName, ProfileContent()) }
            runCurrent()
            controller.confirmImport()
            runCurrent()
            val expected = if (index == 0) originalName else originalName.take(79) + "${index + 1}"
            assertEquals(expected, store.profiles.value.profiles.last().name)
        }
        controller.importDocument { ProfileCodec.Import("everyday", ProfileContent()) }
        runCurrent()
        controller.confirmImport()
        runCurrent()
        assertEquals("everyday2", store.profiles.value.profiles.last().name)
    }

    @Test fun importingAnIndexedNamePreservesItOrIncrementsPastOccupiedIndices() = runTest {
        val store = Store()
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        for (expected in listOf("Май2", "Май3", "Май4")) {
            controller.importDocument { ProfileCodec.Import("Май2", ProfileContent()) }
            runCurrent()
            controller.confirmImport()
            runCurrent()
            assertEquals(expected, store.profiles.value.profiles.last().name)
        }
    }

    @Test fun deletingActiveProfilesSelectsTheNextThenPreviousNeighborInListOrder() = runTest {
        val store = Store()
        store.update { it.add("Second", ProfileContent(), "second").add("Third", ProfileContent(), "third")
            .move("third", 1).select("third") }
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        controller.delete("third")
        runCurrent()
        assertEquals("second", store.profiles.value.activeId)
        controller.delete("second")
        runCurrent()
        assertEquals("first", store.profiles.value.activeId)
        val remaining = store.profiles.value
        controller.delete("first")
        runCurrent()
        assertEquals(remaining, store.profiles.value)
        assertNotNull(controller.state.value.error)
    }

    @Test fun deletingAnInactiveProfileKeepsTheActiveProfile() = runTest {
        val store = Store()
        store.update { it.add("Second", ProfileContent(), "second").add("Third", ProfileContent(), "third").select("third") }
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        controller.delete("second")
        runCurrent()
        assertEquals("third", store.profiles.value.activeId)
        assertEquals(listOf("first", "third"), store.profiles.value.profiles.map { it.id })
    }

    @Test fun newProfilesSpreadTheAppPaletteOverEverySensor() = runTest {
        val store = Store()
        val swatches = listOf(0xFFFF0000L, 0xFF00FF00L, 0xFF0000FFL)
        val controller = ProfilesController(store, backgroundScope) { swatches }
        runCurrent()
        controller.create("Colored")
        runCurrent()
        val style = store.profiles.value.profiles.last().content.appearance
        style.order.forEach { metric ->
            assertTrue(style.sensorColorOverride(metric, SensorColorChannel.Color) in swatches)
        }
    }

    @Test fun newProfilesTurnOnOnlyPanelSensorsAndUseTheNewLook() = runTest {
        val store = Store(ProfileContent(PanelAppearance.fresh()).withCustomPresets())
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        controller.create("Fresh")
        runCurrent()
        val style = store.profiles.value.profiles.last().content.appearance
        val placed = style.visibleMetrics + style.gauges + listOfNotNull(style.historyMetric)
        assertTrue(placed.isNotEmpty())
        assertTrue(placed.none { it in style.disabledMetrics })
        assertEquals(style.listedSensors.filterNot { it in placed }.toSet(), style.disabledMetrics)
        // New profiles share the library but place none of its sensors.
        assertEquals(store.profiles.value.customLibrary.sensors, style.registry.customSensors)
        assertTrue(style.registry.customSensors.isNotEmpty() && style.registry.customSensors.all { it.id in style.disabledMetrics })
        assertEquals(10f, style.globalGaugeWidth)
        assertEquals(2f, style.cornerRadiusDp)
        assertEquals(0, style.textBlockVerticalPaddingDp)
        assertEquals(4, style.textBlockPaddingDp)
        assertEquals(0, style.textSpacingDp)
        assertEquals(.6f, style.textOutlineDp)
        assertTrue(style.colorGaugeCaptions)
        assertTrue(style.registry.customSensors.none { it.preset == "thermal-status" })
        // The new look survives the profile document round trip.
        val decoded = ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(store.profiles.value))
        assertEquals(store.profiles.value.profiles.last().content.appearance, decoded.profiles.last().content.appearance)
    }

    @Test fun writeAndImportFailureLeaveCommittedStateUntouched() = runTest {
        val store = Store()
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        val original = store.profiles.value
        store.fail = true
        controller.create("Charging")
        runCurrent()
        assertEquals(original, store.profiles.value)
        assertNotNull(controller.state.value.error)
        controller.importDocument { throw IOException("No access") }
        runCurrent()
        assertEquals(original, store.profiles.value)
        assertNull(controller.state.value.preview)
    }

    @Test fun exportUsesSelectedSnapshotAndCancelDoesNotWrite() = runTest {
        val store = Store()
        val controller = ProfilesController(store, backgroundScope)
        runCurrent()
        assertTrue(controller.prepareExport("first"))
        store.update { it.rename("first", "Changed after picker opened") }
        var result = ""
        controller.finishExport { result = it }
        runCurrent()
        assertEquals("Everyday", ProfileCodec.decode(result).name)
        assertEquals("Changed after picker opened", store.profiles.value.active.name)
        assertTrue(controller.prepareExport("first"))
        controller.finishExport(null)
        assertFalse(controller.state.value.busy)
    }

    @Test fun editorsFollowSwitchAndRejectAStaleDraft() = runTest {
        val store = Store()
        val appearance = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope)
        val sampling = SamplingEditor(ProfileSamplingStore(store), backgroundScope)
        val positions = PositionEditor(ProfilePositionStore(store), backgroundScope)
        runCurrent()
        val second = ProfileContent(
            appearance = PanelAppearance(textSp = 22f),
            sampling = SamplingSettings(globalMillis = 4000),
            positions = PanelPositions(portrait = PanelPosition.of(0.2, 0.8)),
        )
        store.update { it.add("Second", second, "second").select("second") }
        runCurrent()
        assertEquals(second.appearance, appearance.state.value.saved)
        assertEquals(second.sampling, sampling.state.value.saved)
        assertEquals(second.positions, positions.state.value.saved)
        appearance.begin()
        appearance.change(second.appearance.copy(textSp = 24f))
        store.update { it.select("first") }
        runCurrent()
        appearance.apply()
        runCurrent()
        assertEquals(AppearanceError.Conflict, appearance.state.value.error)
        assertEquals(PanelAppearance(), appearance.state.value.effective)
        assertEquals(24f, appearance.state.value.draft?.textSp)
        assertEquals(12f, store.profiles.value.active.content.appearance.textSp)
        appearance.cancel()
        assertEquals(PanelAppearance(), appearance.state.value.effective)
    }

    @Test fun differentEditorsCannotSilentlyOverwriteARevision() = runTest {
        val store = Store()
        val appearance = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope)
        val sampling = SamplingEditor(ProfileSamplingStore(store), backgroundScope)
        runCurrent()
        appearance.begin()
        sampling.begin()
        appearance.change(PanelAppearance(textSp = 20f))
        sampling.change(SamplingSettings(globalMillis = 900))
        appearance.apply()
        runCurrent()
        sampling.apply()
        runCurrent()
        assertNotNull(sampling.state.value.error)
        assertEquals(2000, store.profiles.value.active.content.sampling.globalMillis.toInt())
        assertEquals(20f, store.profiles.value.active.content.appearance.textSp)
        sampling.cancel()
        sampling.begin()
        sampling.change(SamplingSettings(globalMillis = 900))
        sampling.apply()
        runCurrent()
        assertEquals(900, store.profiles.value.active.content.sampling.globalMillis.toInt())
    }
}
