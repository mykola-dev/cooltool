package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSensorSettingsTest {
    @Test fun merelyOpeningTheUnifiedEditorsDoesNotWriteOrMigrateIntervalModes() = runTest {
        val store = Store()
        val edits = ProfileLiveEdits(store)
        val original = store.profiles.value
        val appearance = AppearanceEditor(ProfileAppearanceStore(store, edits), backgroundScope, liveSave = true)
        val sampling = SamplingEditor(ProfileSamplingStore(store, edits), backgroundScope, liveSave = true)
        runCurrent(); appearance.begin(); sampling.begin()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(original, store.profiles.value)
        assertEquals(0, store.writes)
        assertEquals(RefreshRate.Global, sampling.state.value.draft!!.selection(PanelMetric.BatteryLevel))
    }

    private class Store : ProfileStore {
        override val profiles = MutableStateFlow(ProfileCollection("one", listOf(PanelProfile("one", "Everyday"))))
        var fail = false
        var gate: CompletableDeferred<Unit>? = null
        var writes = 0
        var inFlight = 0
        var maximumInFlight = 0
        override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection {
            inFlight++
            maximumInFlight = maxOf(maximumInFlight, inFlight)
            try {
                gate?.await()
                if (fail) throw IOException("Fixture")
                return change(profiles.value).also { profiles.value = it; writes++ }
            } finally { inFlight-- }
        }
    }

    @Test fun readingTemplateLiveSaveSurvivesBackAndResetDuringAnInFlightWrite() = runTest {
        val store = Store().apply { gate = CompletableDeferred() }
        val editor = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        val metric = PanelMetric.BatteryLevel
        runCurrent(); editor.begin()
        editor.change(editor.state.value.draft!!.copy(readingTemplates = mapOf(metric to "Battery: {value}")))
        editor.cancel()
        advanceTimeBy(121); runCurrent()
        assertEquals(1, store.inFlight)
        assertTrue(store.profiles.value.active.content.appearance.readingTemplates.isEmpty())
        editor.change(editor.state.value.draft!!.copy(readingTemplates = emptyMap()))
        store.gate!!.complete(Unit)
        runCurrent(); advanceTimeBy(121); runCurrent()
        assertEquals(2, store.writes)
        assertTrue(store.profiles.value.active.content.appearance.readingTemplates.isEmpty())
        assertNull(editor.state.value.error)
        editor.cancel()
        assertNull(editor.state.value.draft)
        val reopened = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        runCurrent()
        assertTrue(reopened.state.value.saved!!.readingTemplates.isEmpty())
    }

    @Test fun readingTemplateSaveFailureRetainsValidEditForRetryAndProfileRoundTrip() = runTest {
        val store = Store().apply { fail = true }
        val editor = AppearanceEditor(ProfileAppearanceStore(store), backgroundScope, liveSave = true)
        val metric = PanelMetric.BatteryStatus
        runCurrent(); editor.begin()
        val original = store.profiles.value.active.content
        editor.change(editor.state.value.draft!!.copy(readingTemplates = mapOf(metric to "{{Charging}} {value}")))
        advanceTimeBy(121); runCurrent()
        assertEquals(AppearanceError.Save, editor.state.value.error)
        assertEquals(original, store.profiles.value.active.content)
        editor.cancel()
        assertEquals("{{Charging}} {value}", editor.state.value.draft!!.readingTemplates[metric])
        store.fail = false
        editor.apply(); advanceTimeBy(121); runCurrent()
        assertNull(editor.state.value.error)
        val profile = store.profiles.value.active
        assertEquals("{{Charging}} {value}", profile.content.appearance.readingTemplates[metric])
        assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
        assertEquals(original.sampling, profile.content.sampling)
        assertEquals(original.positions, profile.content.positions)
    }

    @Test fun simultaneousAppearanceSamplingAndPositionSaveDisjointSectionsInOneRevisionLineage() = runTest {
        val store = Store().apply { gate = CompletableDeferred() }
        val edits = ProfileLiveEdits(store)
        val appearance = AppearanceEditor(ProfileAppearanceStore(store, edits), backgroundScope, liveSave = true)
        val sampling = SamplingEditor(ProfileSamplingStore(store, edits), backgroundScope, liveSave = true)
        val position = PositionEditor(ProfilePositionStore(store, edits), backgroundScope, liveSave = true)
        runCurrent(); appearance.begin(); sampling.begin(); position.begin()
        appearance.change(appearance.state.value.draft!!.copy(textSp = 19f))
        sampling.change(sampling.state.value.draft!!.copy(cpuMethod = CpuMethod.LoadAverage, globalMillis = 3_000))
        position.move(PanelOrientation.Portrait, PositionTravel(100.0, 100.0), 0.0, -50.0)
        advanceTimeBy(121); runCurrent()
        assertEquals(1, store.inFlight)
        sampling.change(sampling.state.value.draft!!.copy(memoryMethod = MemoryMethod.FreeCached))
        store.gate!!.complete(Unit)
        runCurrent(); advanceTimeBy(LiveSaveQuietMillis + 1); runCurrent()
        val content = store.profiles.value.active.content
        assertEquals(19f, content.appearance.textSp)
        assertEquals(CpuMethod.LoadAverage, content.sampling.cpuMethod)
        assertEquals(MemoryMethod.FreeCached, content.sampling.memoryMethod)
        assertEquals(3_000L, content.sampling.globalMillis)
        assertEquals(PanelPosition.of(.5, .5), content.positions.portrait)
        assertEquals(1, store.maximumInFlight)
        assertNull(appearance.state.value.error)
        assertNull(sampling.state.value.error)
        assertNull(position.state.value.error)
    }

    @Test fun liveSamplingCoalescesAndOnlyDurableValuesDriveSamplingEvenAfterBack() = runTest {
        val store = Store().apply { gate = CompletableDeferred() }
        val editor = SamplingEditor(ProfileSamplingStore(store), backgroundScope, liveSave = true)
        val active = mutableListOf<SamplingSettings>()
        backgroundScope.launch { editor.settings.collect { active += it } }
        runCurrent(); editor.begin()
        editor.change(SamplingSettings(globalMillis = 1_000))
        editor.change(SamplingSettings(globalMillis = 5_000, cpuMethod = CpuMethod.LoadAverage))
        editor.cancel()
        advanceTimeBy(121); runCurrent()
        assertEquals(2_000L, active.last().globalMillis)
        assertEquals(0, store.writes)
        editor.change(editor.state.value.draft!!.copy(cpuShowRaw = false))
        store.gate!!.complete(Unit)
        runCurrent(); advanceTimeBy(121); runCurrent()
        assertEquals(5_000L, active.last().globalMillis)
        assertFalse(active.last().cpuShowRaw)
        assertEquals(2, store.writes)
        editor.cancel()
        assertNull(editor.state.value.draft)
        val reopened = SamplingEditor(ProfileSamplingStore(store), backgroundScope, liveSave = true)
        runCurrent()
        assertEquals(editor.state.value.saved, reopened.state.value.saved)
    }

    @Test fun failureKeepsPreviousCadenceAndRetainsDraftForExplicitRetry() = runTest {
        val store = Store().apply { fail = true }
        val editor = SamplingEditor(ProfileSamplingStore(store), backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        editor.change(SamplingSettings(globalMillis = 4_000))
        advanceTimeBy(121); runCurrent()
        assertNotNull(editor.state.value.error)
        assertEquals(2_000L, editor.state.value.saved!!.globalMillis)
        editor.cancel()
        assertEquals(4_000L, editor.state.value.draft!!.globalMillis)
        store.fail = false
        editor.apply(); advanceTimeBy(121); runCurrent()
        assertNull(editor.state.value.error)
        assertEquals(4_000L, store.profiles.value.active.content.sampling.globalMillis)
    }

    @Test fun externalMutationIsNotMistakenForAnotherCoordinatedWrite() = runTest {
        val store = Store()
        val edits = ProfileLiveEdits(store)
        val appearance = AppearanceEditor(ProfileAppearanceStore(store, edits), backgroundScope, liveSave = true)
        val sampling = SamplingEditor(ProfileSamplingStore(store, edits), backgroundScope, liveSave = true)
        runCurrent(); appearance.begin(); sampling.begin()
        appearance.change(PanelAppearance(textSp = 18f))
        advanceTimeBy(121); runCurrent()
        store.update { it.rename("one", "External") }; runCurrent()
        sampling.change(SamplingSettings(globalMillis = 7_000))
        advanceTimeBy(121); runCurrent()
        assertTrue(sampling.state.value.conflict)
        assertEquals(2_000L, store.profiles.value.active.content.sampling.globalMillis)
        sampling.apply(); advanceTimeBy(121); runCurrent()
        assertEquals(2_000L, store.profiles.value.active.content.sampling.globalMillis)
        sampling.reloadSaved()
        sampling.change(SamplingSettings(globalMillis = 8_000))
        advanceTimeBy(121); runCurrent()
        assertFalse(sampling.state.value.conflict)
        assertEquals(8_000L, store.profiles.value.active.content.sampling.globalMillis)
        appearance.change(PanelAppearance(textSp = 22f))
        advanceTimeBy(121); runCurrent()
        assertEquals(AppearanceError.Conflict, appearance.state.value.error)
        assertEquals(18f, store.profiles.value.active.content.appearance.textSp)
    }

    @Test fun profileSwitchBeforePendingSaveNeverWritesIntoEitherProfile() = runTest {
        val store = Store()
        val edits = ProfileLiveEdits(store)
        val editor = SamplingEditor(ProfileSamplingStore(store, edits), backgroundScope, liveSave = true)
        runCurrent(); editor.begin(); editor.change(SamplingSettings(globalMillis = 5_000))
        store.update { it.add("Other", ProfileContent(), "two").select("two") }
        advanceTimeBy(121); runCurrent()
        assertTrue(editor.state.value.conflict)
        assertTrue(store.profiles.value.profiles.all { it.content.sampling.globalMillis == 2_000L })
    }

    @Test fun changingGlobalsAndMethodsPreservesEachIntervalsExplicitMode() = runTest {
        val store = Store()
        val editor = SamplingEditor(ProfileSamplingStore(store), backgroundScope, liveSave = true)
        runCurrent(); editor.begin()
        val choices = mapOf(PanelMetric.Clock to RefreshRate.Global,
            PanelMetric.CpuSystem to RefreshRate.Recommended,
            PanelMetric.BatteryLevel to RefreshRate.Custom(5_000))
        editor.change(SamplingSettings(globalMillis = 3_000, overrides = choices, cpuMethod = CpuMethod.LoadAverage))
        advanceTimeBy(121); runCurrent()
        editor.change(editor.state.value.draft!!.copy(globalMillis = 9_000, cpuMethod = CpuMethod.IdleEstimate))
        advanceTimeBy(121); runCurrent()
        val saved = store.profiles.value.active.content.sampling
        assertEquals(choices, saved.overrides)
        assertEquals(9_000L, saved.requestedMillis(PanelMetric.Clock))
        assertEquals(CpuMethod.IdleEstimate.recommendedMillis, saved.requestedMillis(PanelMetric.CpuSystem))
        assertEquals(5_000L, saved.requestedMillis(PanelMetric.BatteryLevel))
    }
}
