package ds.cooltool.engine

import ds.cooltool.metrics.AppearanceStore
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.EditSessionStore
import ds.cooltool.metrics.ProfileConflict
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

enum class AppearanceError { Load, Save, Conflict }

data class AppearanceEditState(
    val saved: PanelAppearance? = null,
    val draft: PanelAppearance? = null,
    val saving: Boolean = false,
    val error: AppearanceError? = null,
) {
    val effective get() = draft?.takeUnless { error == AppearanceError.Save || error == AppearanceError.Conflict } ?: saved ?: PanelAppearance()
}

/** Main-confined editor. Live mode coalesces valid changes and serializes durable writes. */
class AppearanceEditor(
    private val store: AppearanceStore, private val scope: CoroutineScope,
    val liveSave: Boolean = false,
) {
    private val mutable = MutableStateFlow(AppearanceEditState())
    val state = mutable.asStateFlow()
    // An overlay must measure its saved content, not a temporary default profile.
    val appearance = state.filter { it.saved != null }.map { it.effective }.distinctUntilChanged()
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    init { load() }

    fun retryLoad() {
        if (state.value.error == AppearanceError.Load) load()
    }

    private fun load() {
        loadJob?.cancel()
        mutable.value = AppearanceEditState()
        loadJob = scope.launch {
            try {
                store.appearance.collect { saved ->
                    mutable.value = if (state.value.draft == null && !state.value.saving) AppearanceEditState(saved = saved)
                    else state.value.copy(saved = saved)
                }
            } catch (_: IOException) {
                mutable.value = AppearanceEditState(error = AppearanceError.Load)
            }
        }
    }

    fun begin() {
        val current = state.value
        if (current.saved != null && current.draft == null) {
            (store as? EditSessionStore)?.beginEdit()
            mutable.value = current.copy(draft = current.saved)
        }
    }

    fun change(value: PanelAppearance) {
        val current = state.value
        if (current.draft != null && (!current.saving || liveSave) && current.error != AppearanceError.Conflict) {
            mutable.value = current.copy(draft = value, error = null)
            if (liveSave) writeLive()
        }
    }

    fun cancel() {
        val current = state.value
        if (liveSave && current.draft != current.saved) return
        if (!current.saving) mutable.value = current.copy(draft = null, error = null)
    }

    fun apply() {
        if (liveSave) { writeLive(); return }
        val current = state.value
        val draft = current.draft ?: return
        if (current.saving) return
        if (draft == current.saved) {
            cancel()
            return
        }
        mutable.value = current.copy(saving = true, error = null)
        scope.launch {
            try {
                store.save(draft)
                mutable.value = AppearanceEditState(saved = draft)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, error = AppearanceError.Conflict)
            } catch (_: IOException) {
                mutable.value = state.value.copy(saving = false, error = AppearanceError.Save)
            }
        }
    }

    fun reloadSaved() {
        if (state.value.saving) return
        mutable.value = state.value.copy(draft = null, error = null)
        begin()
    }

    private fun writeLive() {
        val current = state.value
        if (saveJob?.isActive == true || current.draft == null ||
            current.draft == current.saved || current.error == AppearanceError.Conflict) return
        mutable.value = current.copy(saving = true, error = null)
        saveJob = scope.launch {
            try {
                while (true) {
                    delay(120) // Batch slider/joystick bursts, without canceling an IO already in progress.
                    val value = state.value.draft ?: break
                    if (value == state.value.saved) break
                    store.save(value)
                    mutable.value = state.value.copy(saved = value)
                    if (state.value.draft == value) break
                }
                mutable.value = state.value.copy(saving = false)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, error = AppearanceError.Conflict)
            } catch (_: IOException) {
                mutable.value = state.value.copy(saving = false, error = AppearanceError.Save)
            }
        }
    }
}
