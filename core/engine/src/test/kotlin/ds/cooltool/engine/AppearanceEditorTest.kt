package ds.cooltool.engine

import ds.cooltool.metrics.AppearanceStore
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.PanelPalette
import ds.cooltool.metrics.SensorPalette
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppearanceEditorTest {
    @Test
    fun overlayDoesNotMeasurePlaceholderAppearanceWhileLoading() = runTest {
        val loaded = CompletableDeferred<Unit>()
        val saved = PanelAppearance(widthDp = 0, gaugeWidthDp = 8f, gaugeHeightDp = 53)
        val store = object : AppearanceStore {
            override val appearance = flow { loaded.await(); emit(saved) }
            override suspend fun save(appearance: PanelAppearance) = Unit
        }
        val editor = AppearanceEditor(store, backgroundScope)
        val received = mutableListOf<PanelAppearance>()
        backgroundScope.launch { editor.appearance.collect { received += it } }
        runCurrent()
        assertEquals(emptyList<PanelAppearance>(), received)
        loaded.complete(Unit)
        runCurrent()
        assertEquals(listOf(saved), received)
    }

    @Test
    fun draftPreviewsWithoutWritesAndCancelRestores() = runTest {
        val store = Store()
        val editor = AppearanceEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        val changed = PanelAppearance(
            visibleMetrics = setOf(PanelMetric.BatteryTemperature, PanelMetric.MemoryAvailable),
            textSp = 18f,
            gaugeWidthDp = 28f,
            palette = PanelPalette(background = 0x4D000000L, chart = 0x66123456L, sensors = mapOf(
                PanelMetric.BatteryTemperature to SensorPalette(text = 0xFFFFFFFFL),
                PanelMetric.MemoryAvailable to SensorPalette(text = 0xFF58C4F6L))),
            readingTemplates = mapOf(PanelMetric.BatteryTemperature to "Temperature: {value}"),
            chartBarWidthDp = 7f,
        )
        editor.change(changed)
        assertEquals(changed, editor.state.value.effective)
        assertEquals(0, store.writes)
        editor.cancel()
        assertEquals(PanelAppearance(), editor.state.value.effective)
        assertNull(editor.state.value.draft)
        editor.begin()
        editor.change(changed)
        editor.apply()
        runCurrent()
        assertEquals(1, store.writes)
        val reopened = AppearanceEditor(store, backgroundScope)
        runCurrent()
        assertEquals(changed, reopened.state.value.saved)
    }

    @Test
    fun failureRestoresCommittedAppearanceAndRetainsRetry() = runTest {
        val store = Store()
        val editor = AppearanceEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        val changed = PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable),
            palette = PanelPalette(background = 0L, sensors = mapOf(PanelMetric.MemoryAvailable to SensorPalette(text = 0xFFFFCD57L))),
            gaugeWidthDp = 6f,
            readingTemplates = mapOf(PanelMetric.MemoryAvailable to "[{value}]"))
        editor.change(changed)
        store.fail = true
        editor.apply()
        runCurrent()
        assertEquals(AppearanceError.Save, editor.state.value.error)
        assertEquals(PanelAppearance(), editor.state.value.effective)
        assertEquals(changed, editor.state.value.draft)
        store.fail = false
        editor.apply()
        runCurrent()
        assertEquals(changed, editor.state.value.saved)
        assertNull(editor.state.value.draft)
    }

    @Test
    fun applyInProgressRejectsDuplicateWritesAndDraftChanges() = runTest {
        val store = Store().apply { saveGate = CompletableDeferred() }
        val editor = AppearanceEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        val changed = PanelAppearance(textSp = 24f, opacityPercent = 0)
        editor.change(changed)
        editor.apply()
        runCurrent()
        assertEquals(true, editor.state.value.saving)
        editor.apply()
        editor.cancel()
        editor.change(PanelAppearance(visibleMetrics = setOf(PanelMetric.BatteryLevel)))
        assertEquals(changed, editor.state.value.draft)
        assertEquals(changed, editor.state.value.effective)
        store.saveGate!!.complete(Unit)
        runCurrent()
        assertEquals(1, store.writes)
        assertEquals(changed, editor.state.value.saved)
        assertNull(editor.state.value.draft)
        assertEquals(false, editor.state.value.saving)
    }

    @Test
    fun unchangedApplyDoesNotWriteAndBeginDoesNotReplaceDraft() = runTest {
        val store = Store()
        val editor = AppearanceEditor(store, backgroundScope)
        runCurrent()
        editor.begin()
        editor.apply()
        runCurrent()
        assertEquals(0, store.writes)
        assertNull(editor.state.value.draft)
        editor.begin()
        val changed = PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable), textSp = 10f)
        editor.change(changed)
        editor.begin()
        assertEquals(changed, editor.state.value.draft)
    }

    @Test
    fun loadFailureCanBeRetriedWithoutOverwritingStorage() = runTest {
        val store = Store().apply { fail = true }
        val editor = AppearanceEditor(store, backgroundScope)
        runCurrent()
        assertEquals(AppearanceError.Load, editor.state.value.error)
        editor.begin()
        assertNull(editor.state.value.draft)
        store.fail = false
        editor.retryLoad()
        runCurrent()
        assertEquals(PanelAppearance(), editor.state.value.saved)
        assertEquals(0, store.writes)
    }

    private class Store : AppearanceStore {
        var saved = PanelAppearance()
        var writes = 0
        var fail = false
        var saveGate: CompletableDeferred<Unit>? = null
        override val appearance = flow {
            if (fail) throw IOException("Test read failure")
            emit(saved)
        }
        override suspend fun save(appearance: PanelAppearance) {
            saveGate?.await()
            if (fail) throw IOException("Test write failure")
            writes++
            saved = appearance
        }
    }
}
