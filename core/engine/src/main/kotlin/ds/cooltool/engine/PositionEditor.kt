package ds.cooltool.engine

import ds.cooltool.metrics.PanelOrientation
import ds.cooltool.metrics.PanelPosition
import ds.cooltool.metrics.PanelPositions
import ds.cooltool.metrics.PositionStore
import ds.cooltool.metrics.PositionTravel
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

enum class PositionError { Load, Save, Conflict }

data class PositionEditState(
    val saved: PanelPositions? = null,
    val draft: PanelPositions? = null,
    val saving: Boolean = false,
    val error: PositionError? = null,
) {
    val effective get() = draft?.takeUnless { error == PositionError.Save || error == PositionError.Conflict } ?: saved ?: PanelPositions()
}

/** How long a live-saved position must stay unchanged before it is written. */
const val LiveSaveQuietMillis = 250L

/** Main-confined editor; keeps the draft in process across Activity recreation. */
class PositionEditor(
    private val store: PositionStore, private val scope: CoroutineScope,
    val liveSave: Boolean = false,
) {
    private val mutable = MutableStateFlow(PositionEditState())
    val state = mutable.asStateFlow()
    // The overlay must not animate at the placeholder top-right position
    // while the actual persisted position is still being loaded.
    val positions = state.filter { it.saved != null }.map { it.effective }.distinctUntilChanged()
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    private var loadedProfile: String? = null

    init { load() }

    fun retryLoad() {
        if (state.value.error == PositionError.Load) load()
    }

    private fun load() {
        loadJob?.cancel()
        mutable.value = PositionEditState()
        loadJob = scope.launch {
            try {
                store.positions.collect { saved ->
                    val session = store as? EditSessionStore
                    val profile = session?.activeProfileId
                    val switched = loadedProfile != null && profile != loadedProfile
                    loadedProfile = profile
                    val current = state.value
                    mutable.value = when {
                        // Another profile became active: its own place replaces the previous profile's
                        // draft, and an open editor (the Power joystick) continues on it, never in conflict.
                        switched -> {
                            saveJob?.cancel()
                            if (current.draft == null) PositionEditState(saved = saved)
                            else PositionEditState(saved = saved, draft = saved).also { session?.beginEdit() }
                        }
                        current.draft == null && !current.saving -> PositionEditState(saved = saved)
                        else -> current.copy(saved = saved)
                    }
                }
            } catch (_: IOException) {
                mutable.value = PositionEditState(error = PositionError.Load)
            }
        }
    }

    fun begin() {
        val current = state.value
        if (current.draft == null && current.saved != null) {
            (store as? EditSessionStore)?.beginEdit()
            mutable.value = current.copy(draft = current.saved)
        }
    }

    fun move(orientation: PanelOrientation, travel: PositionTravel, dx: Double, dy: Double) {
        edit(orientation) { it.move(dx, dy, travel) }
    }

    fun reset(orientation: PanelOrientation) = edit(orientation) { PanelPosition.BottomCenter }

    /** Quick-alignment preset: snaps either axis to a normalized edge or centre (null keeps it). */
    fun align(orientation: PanelOrientation, x: Double? = null, y: Double? = null) =
        edit(orientation) { PanelPosition.of(x ?: it.x, y ?: it.y) }

    private fun edit(orientation: PanelOrientation, change: (PanelPosition) -> PanelPosition) {
        val current = state.value
        val draft = current.draft ?: return
        if ((!current.saving || liveSave) && current.error != PositionError.Conflict) {
            mutable.value = current.copy(draft = draft.with(orientation, change(draft[orientation])), error = null)
            if (liveSave) writeLive()
        }
    }

    fun cancel() {
        val current = state.value
        if (liveSave && current.draft != current.saved) return
        if (current.draft != null && !current.saving) mutable.value = current.copy(draft = null, error = null)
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
                mutable.value = PositionEditState(saved = draft)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, error = PositionError.Conflict)
            } catch (_: IOException) {
                // Keep the editor and its intended draft open, but put the actual window back.
                mutable.value = state.value.copy(saving = false, error = PositionError.Save)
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
            current.draft == current.saved || current.error == PositionError.Conflict) return
        mutable.value = current.copy(saving = true, error = null)
        saveJob = scope.launch {
            try {
                while (true) {
                    // A held joystick moves the draft every frame: the overlay follows the draft at
                    // once, and the profile is written only after the panel rests for a moment.
                    var value = state.value.draft ?: break
                    while (true) {
                        delay(LiveSaveQuietMillis)
                        val now = state.value.draft ?: break
                        if (now == value) break
                        value = now
                    }
                    value = state.value.draft ?: break
                    if (value == state.value.saved) break
                    store.save(value)
                    mutable.value = state.value.copy(saved = value)
                    if (state.value.draft == value) break
                }
                mutable.value = state.value.copy(saving = false)
            } catch (_: ProfileConflict) {
                mutable.value = state.value.copy(saving = false, error = PositionError.Conflict)
            } catch (_: IOException) {
                mutable.value = state.value.copy(saving = false, error = PositionError.Save)
            }
        }
    }
}
