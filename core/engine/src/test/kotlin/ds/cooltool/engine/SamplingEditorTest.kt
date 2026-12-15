package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SamplingEditorTest {
    @Test fun draftsDoNotAffectSamplingAndAtomicSaveCanBeRetried() = runTest {
        val store = Store()
        val editor = SamplingEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        val changed = SamplingSettings(globalMillis = 1_000, overrides = mapOf(PanelMetric.Clock to RefreshRate.Global))
        editor.change(changed)
        assertEquals(SamplingSettings(), editor.state.value.saved)
        editor.cancel()
        assertNull(editor.state.value.draft)
        editor.begin(); editor.change(changed)
        store.fail = true
        editor.apply(); runCurrent()
        assertNotNull(editor.state.value.error)
        assertEquals(SamplingSettings(), editor.state.value.saved)
        assertEquals(changed, editor.state.value.draft)
        store.fail = false
        editor.apply(); runCurrent()
        assertEquals(changed, editor.state.value.saved)
        val reopened = SamplingEditor(store, backgroundScope)
        runCurrent()
        assertEquals(changed, reopened.state.value.saved)
    }
    @Test fun pendingSaveBlocksDuplicateChangesAndCancellation() = runTest {
        val store = Store().apply { gate = CompletableDeferred() }
        val editor = SamplingEditor(store, backgroundScope)
        runCurrent(); editor.begin()
        val changed = SamplingSettings(globalMillis = 5_000)
        editor.change(changed); editor.apply(); runCurrent()
        editor.apply(); editor.cancel(); editor.change(SamplingSettings())
        assertEquals(changed, editor.state.value.draft)
        store.gate!!.complete(Unit); runCurrent()
        assertEquals(1, store.writes)
        assertEquals(changed, editor.state.value.saved)
    }
    private class Store : SamplingStore {
        var saved = SamplingSettings()
        var fail = false
        var gate: CompletableDeferred<Unit>? = null
        var writes = 0
        override val settings = flow { emit(saved) }
        override suspend fun save(settings: SamplingSettings) {
            gate?.await()
            if (fail) throw IOException()
            saved = settings; writes++
        }
    }
}
