package ds.cooltool

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import ds.cooltool.engine.ProfilesState
import ds.cooltool.metrics.PositionVector
import ds.cooltool.metrics.Problem

/** The shell needs profile transitions, not every persisted slider step. */
internal data class ProfileNavigationFacts(
    val activeId: String?,
    val busy: Boolean,
    val previewing: Boolean,
    val error: Problem?,
)

internal fun State<ProfilesState>.navigationFacts() = derivedStateOf(structuralEqualityPolicy()) {
    val state = value
    ProfileNavigationFacts(state.saved?.activeId, state.busy, state.preview != null, state.error)
}

internal fun State<PositionVector?>.isHeld() = derivedStateOf(structuralEqualityPolicy()) { value != null }

/**
 * [busy] as the controls should show it: only once it has lasted [delayMillis]. A quick profile
 * commit then never greys out the screen; the controllers still ignore overlapping requests.
 */
@androidx.compose.runtime.Composable
internal fun rememberShownBusy(busy: Boolean, delayMillis: Long = 400): Boolean {
    val shown = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(busy) {
        if (busy) {
            kotlinx.coroutines.delay(delayMillis)
            shown.value = true
        } else shown.value = false
    }
    return busy && shown.value
}
