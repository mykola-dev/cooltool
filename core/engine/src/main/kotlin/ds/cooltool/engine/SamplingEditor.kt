package ds.cooltool.engine

import ds.cooltool.metrics.SamplingSettings
import ds.cooltool.metrics.SamplingStore
import ds.cooltool.metrics.EditSessionStore
import ds.cooltool.metrics.ProfileConflict
import kotlinx.coroutines.Job
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

data class SamplingEditState(
    val saved: SamplingSettings? = null,
    val draft: SamplingSettings? = null,
    val saving: Boolean = false,
    val error: SamplingError? = null,
    val conflict: Boolean = false,
)

enum class SamplingError { Load, Save, Conflict }

/** Only durable settings drive sampling, including in coalescing live-save mode. */
class SamplingEditor(
    private val store: SamplingStore, private val scope: CoroutineScope, val liveSave: Boolean = false,
) {
    private val mutable = MutableStateFlow(SamplingEditState())
    val state = mutable.asStateFlow()
    val settings = state.map { it.saved ?: SamplingSettings() }.distinctUntilChanged()
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    init { load() }
    fun load() {
        if (state.value.saving) return
        loadJob?.cancel()
        loadJob = scope.launch {
            try {
                store.settings.collect { saved ->
                    mutable.value = if (state.value.draft == null && !state.value.saving) SamplingEditState(saved = saved)
                    else state.value.copy(saved = saved)
                }
            } catch (_: IOException) {
                mutable.value = SamplingEditState(error = SamplingError.Load)
            }
        }
    }
    fun begin() {
        val current = state.value
        if (current.saved != null && current.draft == null) {
            (store as? EditSessionStore)?.beginEdit()
            mutable.value = current.copy(draft = current.saved, error = null, conflict = false)
        }
    }
    fun change(value: SamplingSettings) {
        val current = state.value
        if ((!current.saving || liveSave) && current.draft != null && !current.conflict) {
            mutable.value = current.copy(draft = value, error = null)
            if (liveSave) writeLive()
        }
    }
    fun cancel() {
        if (liveSave && state.value.draft != state.value.saved) return
        if (!state.value.saving) mutable.value = state.value.copy(draft = null, error = null, conflict = false)
    }
    fun reloadSaved() {
        if (state.value.saving) return
        mutable.value = state.value.copy(draft = null, error = null, conflict = false)
        begin()
    }
    fun apply() {
        if (liveSave) { writeLive(); return }
        val current = state.value
        val draft = current.draft ?: return
        if (current.saving) return
        if (draft == current.saved) { cancel(); return }
        mutable.value = current.copy(saving = true, error = null)
        scope.launch {
            try {
                store.save(draft)
                mutable.value = SamplingEditState(saved = draft)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, conflict = true, error = SamplingError.Conflict)
            } catch (_: IOException) {
                mutable.value = state.value.copy(saving = false, error = SamplingError.Save)
            }
        }
    }

    private fun writeLive() {
        val current = state.value
        if (saveJob?.isActive == true || current.draft == null ||
            current.draft == current.saved || current.conflict) return
        mutable.value = current.copy(saving = true, error = null)
        saveJob = scope.launch {
            try {
                while (true) {
                    delay(120)
                    val value = state.value.draft ?: break
                    if (value == state.value.saved) break
                    store.save(value)
                    mutable.value = state.value.copy(saved = value)
                    if (state.value.draft == value) break
                }
                mutable.value = state.value.copy(saving = false)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, conflict = true,
                    error = SamplingError.Conflict)
            } catch (_: IOException) {
                mutable.value = state.value.copy(saving = false,
                    error = SamplingError.Save)
            }
        }
    }
}
