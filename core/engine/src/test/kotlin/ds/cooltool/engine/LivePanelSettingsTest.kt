package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LivePanelSettingsTest {
    @Test fun sensorStyleThenSamplingThenStyleUseSeparateFreshRevisionSessions() = runTest {
        val store = Profiles()
        val appearance = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        val sampling = SamplingEditor(ProfileSamplingStore(store), backgroundScope)
        runCurrent(); appearance.begin()
        appearance.change(appearance.state.value.draft!!.withSensorPalette(PanelMetric.BatteryLevel,
            SensorPalette(text = 0x80123456L)))
        advanceTimeBy(121); runCurrent()
        appearance.cancel(); sampling.begin()
        sampling.change(sampling.state.value.draft!!.copy(globalMillis = 3000))
        sampling.apply(); runCurrent()
        appearance.begin()
        appearance.change(appearance.state.value.draft!!.copy(
            readingTemplates = mapOf(PanelMetric.BatteryLevel to "Power {value}")))
        advanceTimeBy(121); runCurrent()
        val content = store.profiles.value.active.content
        assertEquals(3000L, content.sampling.globalMillis)
        assertEquals(0x80123456L, content.appearance.staticArgb(PanelMetric.BatteryLevel))
        assertEquals("Power {value}", content.appearance.readingTemplates[PanelMetric.BatteryLevel])
        assertNull(appearance.state.value.error); assertNull(sampling.state.value.error)
    }

    private class AppearanceMemory : AppearanceStore {
        override val appearance = MutableStateFlow(PanelAppearance())
        val writes = mutableListOf<PanelAppearance>()
        var gate: CompletableDeferred<Unit>? = null
        var fail = false
        override suspend fun save(appearance: PanelAppearance) {
            gate?.await()
            if (fail) throw IOException("Fixture")
            writes += appearance
            this.appearance.value = appearance
        }
    }

    private class Profiles : ProfileStore {
        override val profiles = MutableStateFlow(ProfileCollection("one", listOf(PanelProfile("one", "One"))))
        override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection =
            change(profiles.value).also { profiles.value = it }
    }

    @Test fun validChangesCoalesceAndBackgroundCancelCannotDiscardPendingWrite() = runTest {
        val store = AppearanceMemory()
        val editor = AppearanceEditor(store, backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(PanelAppearance(textSp = 16f))
        editor.change(PanelAppearance(textSp = 20f))
        editor.cancel()
        assertEquals(20f, editor.state.value.effective.textSp)
        advanceTimeBy(121); runCurrent()
        assertEquals(listOf(PanelAppearance(textSp = 20f)), store.writes)
        assertEquals(editor.state.value.draft, editor.state.value.saved)
        assertFalse(editor.state.value.saving)
        editor.cancel()
        assertNull(editor.state.value.draft)
    }

    @Test fun editsDuringAnInFlightWriteAreSerializedAndLatestValueWins() = runTest {
        val store = AppearanceMemory().apply { gate = CompletableDeferred() }
        val editor = AppearanceEditor(store, backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(PanelAppearance(textSp = 16f))
        advanceTimeBy(121); runCurrent()
        editor.change(PanelAppearance(textSp = 22f))
        store.gate!!.complete(Unit)
        runCurrent()
        assertEquals(22f, editor.state.value.draft?.textSp)
        advanceTimeBy(121); runCurrent()
        assertEquals(listOf(16f, 22f), store.writes.map { it.textSp })
        assertEquals(22f, editor.state.value.saved?.textSp)
    }

    @Test fun writeFailureRetainsIntendedSettingsAndRetrySavesThem() = runTest {
        val store = AppearanceMemory().apply { fail = true }
        val editor = AppearanceEditor(store, backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(PanelAppearance(textSp = 18f))
        advanceTimeBy(121); runCurrent()
        assertEquals(AppearanceError.Save, editor.state.value.error)
        editor.cancel()
        assertEquals(18f, editor.state.value.draft?.textSp)
        assertEquals(12f, editor.state.value.effective.textSp)
        store.fail = false
        editor.apply()
        advanceTimeBy(121); runCurrent()
        assertNull(editor.state.value.error)
        assertEquals(18f, editor.state.value.saved?.textSp)
    }

    @Test fun ownLiveWritesAdvanceRevisionButExternalEditsAreNeverRebased() = runTest {
        val store = Profiles()
        val editor = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(PanelAppearance(textSp = 16f))
        advanceTimeBy(121); runCurrent()
        editor.change(PanelAppearance(textSp = 18f))
        advanceTimeBy(121); runCurrent()
        assertEquals(2L, store.profiles.value.active.revision)
        assertEquals(18f, store.profiles.value.active.content.appearance.textSp)
        store.update { it.rename("one", "External") }
        runCurrent()
        editor.change(PanelAppearance(textSp = 24f))
        advanceTimeBy(121); runCurrent()
        assertEquals(AppearanceError.Conflict, editor.state.value.error)
        assertEquals(18f, store.profiles.value.active.content.appearance.textSp)
        assertEquals(24f, editor.state.value.draft?.textSp)
        editor.reloadSaved()
        editor.change(PanelAppearance(textSp = 20f))
        advanceTimeBy(121); runCurrent()
        assertEquals(20f, store.profiles.value.active.content.appearance.textSp)
    }

    @Test fun profileSwitchBeforeWriteFailsClosedAndPreservesBothProfiles() = runTest {
        val store = Profiles()
        val editor = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(PanelAppearance(textSp = 22f))
        store.update { it.add("Two", ProfileContent(), "two").select("two") }
        advanceTimeBy(121); runCurrent()
        assertEquals(AppearanceError.Conflict, editor.state.value.error)
        assertTrue(store.profiles.value.profiles.all { it.content.appearance.textSp == 12f })
    }

    @Test fun openPositionEditorFollowsAProfileSwitchWithoutConflict() = runTest {
        val store = Profiles()
        val position = PositionEditor(ProfilePositionStore(store), backgroundScope, liveSave = true)
        runCurrent(); position.begin()
        val travel = PositionTravel(100.0, 100.0)
        position.move(PanelOrientation.Portrait, travel, 0.0, -25.0)
        advanceTimeBy(LiveSaveQuietMillis + 1); runCurrent()
        val two = PanelPositions(portrait = PanelPosition.of(.0, .0))
        store.update { it.add("Two", ProfileContent(positions = two), "two").select("two") }
        runCurrent()
        // The second profile's own place, not the first one's draft.
        assertEquals(two, position.state.value.effective)
        position.move(PanelOrientation.Portrait, travel, 10.0, 0.0)
        assertEquals(PanelPosition.of(.1, .0), position.state.value.effective.portrait)
        advanceTimeBy(LiveSaveQuietMillis + 1); runCurrent()
        assertNull(position.state.value.error)
        assertEquals(PanelPosition.of(.1, .0), store.profiles.value.active.content.positions.portrait)
        assertEquals(PanelPosition.of(.5, .75), store.profiles.value.profiles.first { it.id == "one" }.content.positions.portrait)
    }

    @Test fun positionAndAppearancePersistAcrossSerialTabSessionsWithoutApply() = runTest {
        val store = Profiles()
        val position = PositionEditor(ProfilePositionStore(store), backgroundScope, liveSave = true)
        val appearance = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        runCurrent(); position.begin()
        val travel = PositionTravel(100.0, 100.0)
        position.move(PanelOrientation.Portrait, travel, 0.0, -25.0)
        position.move(PanelOrientation.Portrait, travel, 0.0, -25.0)
        position.cancel()
        advanceTimeBy(LiveSaveQuietMillis + 1); runCurrent()
        assertEquals(PanelPosition.of(.5, .5), store.profiles.value.active.content.positions.portrait)
        position.cancel(); appearance.begin()
        appearance.change(PanelAppearance(textSp = 18f))
        advanceTimeBy(121); runCurrent()
        appearance.cancel(); position.begin()
        position.move(PanelOrientation.Landscape, travel, 0.0, -100.0)
        advanceTimeBy(LiveSaveQuietMillis + 1); runCurrent()
        val content = store.profiles.value.active.content
        assertEquals(18f, content.appearance.textSp)
        assertEquals(PanelPosition.of(.5, .5), content.positions.portrait)
        assertEquals(PanelPosition.of(.5, .0), content.positions.landscape)
        assertNull(position.state.value.error)
    }
}
