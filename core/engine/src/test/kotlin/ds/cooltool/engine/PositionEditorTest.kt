package ds.cooltool.engine

import ds.cooltool.metrics.PanelOrientation.Landscape
import ds.cooltool.metrics.PanelOrientation.Portrait
import ds.cooltool.metrics.PanelPosition
import ds.cooltool.metrics.PanelPositions
import ds.cooltool.metrics.PositionStore
import ds.cooltool.metrics.PositionTravel
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PositionEditorTest {
    private val travel = PositionTravel(100.0, 100.0)

    @Test
    fun alignSnapsOneAxisAndKeepsTheOther() = runTest {
        val editor = PositionEditor(TestStore(), backgroundScope, liveSave = true)
        runCurrent()
        editor.begin()
        editor.align(Portrait, x = .5)
        assertEquals(PanelPosition.of(.5, 0.0), editor.state.value.effective[Portrait])
        editor.align(Portrait, y = 1.0)
        assertEquals(PanelPosition.BottomCenter, editor.state.value.effective[Portrait])
        assertEquals(PanelPosition.TopRight, editor.state.value.effective[Landscape])
    }

    @Test
    fun newProfilesDefaultToBottomCenter() {
        assertEquals(PanelPositions(PanelPosition.BottomCenter, PanelPosition.BottomCenter), PanelPositions())
    }

    @Test
    fun repeatedLiveNudgesClampAndPersistLatestPositionWithoutChangingOtherOrientation() = runTest {
        val store = TestStore()
        val editor = PositionEditor(store, backgroundScope, liveSave = true)
        runCurrent()
        editor.begin()
        repeat(150) { editor.move(Portrait, travel, -1.0, 1.0) }
        assertEquals(PanelPosition.of(0.0, 1.0), editor.state.value.effective[Portrait])
        assertEquals(PanelPosition.TopRight, editor.state.value.effective[Landscape])
        advanceTimeBy(LiveSaveQuietMillis + 1)
        runCurrent()
        assertEquals(editor.state.value.effective, store.saved)
        assertEquals(1, store.writes)
    }

    @Test
    fun relativeMovementWhileUnmeasuredAndMeasuredNudgesShareNormalizedPersistence() = runTest {
        val store = TestStore()
        val editor = PositionEditor(store, backgroundScope, liveSave = true)
        runCurrent()
        editor.begin()
        editor.move(Portrait, PositionTravel(400.0, 800.0), -100.0, 200.0)
        assertEquals(PanelPosition.of(.75, .25), editor.state.value.effective[Portrait])
        // Once the actual host reports its travel, one dp uses that extent.
        editor.move(Portrait, PositionTravel(200.0, 600.0), -1.0, 1.0)
        assertEquals(.745, editor.state.value.effective[Portrait].x, 1e-10)
        assertEquals(.25 + 1.0 / 600, editor.state.value.effective[Portrait].y, 1e-10)
        editor.reset(Landscape)
        advanceTimeBy(LiveSaveQuietMillis + 1)
        runCurrent()
        assertEquals(editor.state.value.effective, store.saved)
        assertEquals(PanelPosition.BottomCenter, store.saved.landscape)
    }

    @Test
    fun overlayReceivesNoPlaceholderPositionBeforeSavedPositionLoads() = runTest {
        val loaded = CompletableDeferred<Unit>()
        val saved = PanelPositions(portrait = PanelPosition.of(.5, 1.0))
        val store = object : PositionStore {
            override val positions = flow { loaded.await(); emit(saved) }
            override suspend fun save(positions: PanelPositions) = Unit
        }
        val editor = PositionEditor(store, backgroundScope)
        val received = mutableListOf<PanelPositions>()
        backgroundScope.launch { editor.positions.collect { received += it } }
        runCurrent()
        assertEquals(emptyList<PanelPositions>(), received)
        loaded.complete(Unit)
        runCurrent()
        assertEquals(listOf(saved), received)
    }

    @Test
    fun onlyApplyPersistsAndOrientationEditsDoNotInterfere() = runTest {
        val store = TestStore()
        val editor = PositionEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        editor.move(Portrait, travel, -25.0, 70.0)
        assertEquals(PanelPosition.of(0.75, 0.7), editor.state.value.effective[Portrait])
        assertEquals(PanelPosition.TopRight, editor.state.value.effective[Landscape])
        assertEquals(0, store.writes)
        editor.cancel()
        assertEquals(start, editor.state.value.effective)

        editor.begin()
        editor.move(Landscape, travel, -75.0, 10.0)
        editor.apply()
        runCurrent()
        assertEquals(1, store.writes)
        assertNull(editor.state.value.draft)
        val reopened = PositionEditor(store, backgroundScope)
        runCurrent()
        assertEquals(PanelPosition.TopRight, reopened.state.value.effective[Portrait])
        assertEquals(PanelPosition.of(0.25, 0.1), reopened.state.value.effective[Landscape])
    }

    @Test
    fun failedWriteRollsWindowBackAndRetainsDraftForRetry() = runTest {
        val store = TestStore()
        val editor = PositionEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        editor.move(Portrait, travel, -25.0, 70.0)
        store.fail = true
        editor.apply()
        runCurrent()
        assertEquals(PositionError.Save, editor.state.value.error)
        assertEquals(start, editor.state.value.effective)
        assertEquals(PanelPosition.of(0.75, 0.7), editor.state.value.draft?.portrait)

        store.fail = false
        editor.apply()
        runCurrent()
        assertEquals(PanelPosition.of(0.75, 0.7), editor.state.value.saved?.portrait)
        assertNull(editor.state.value.draft)
    }

    private class TestStore : PositionStore {
        var saved = start
        var writes = 0
        var fail = false
        override val positions = flow { emit(saved) }

        override suspend fun save(positions: PanelPositions) {
            if (fail) throw IOException("Test write failure")
            writes++
            saved = positions
        }
    }
}

private val start = PanelPositions(PanelPosition.TopRight, PanelPosition.TopRight)
