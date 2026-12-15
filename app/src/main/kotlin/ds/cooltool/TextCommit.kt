package ds.cooltool

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction

/**
 * Text fields that edit locally and save once: when focus leaves a field (the next field, Done,
 * the keyboard hidden) or the screen closes. Typing never writes the profile, so a save landing
 * mid-word can never reset the text or the cursor. [editing] is true while one of the fields has
 * focus; an edit made without focus (a clear or reset button) saves at once through [edit].
 */
@Stable
internal class TextCommit(private val commit: State<() -> Unit>, private val focusManager: FocusManager) {
    private var focused by mutableIntStateOf(0)
    val editing: Boolean get() = focused > 0

    /** Applies a local edit; saves it at once unless a field is being edited. */
    fun edit(apply: () -> Unit) {
        apply()
        if (!editing) commit.value()
    }

    /** Done on the keyboard: leaves the field, which saves it. */
    val keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
    val keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })

    /** Tracks one field's focus; it saves when that field loses focus. */
    @Composable
    fun field(): Modifier {
        val had = remember { booleanArrayOf(false) }
        DisposableEffect(Unit) { onDispose { if (had[0]) { had[0] = false; focused--; commit.value() } } }
        return Modifier.onFocusChanged { state ->
            if (state.hasFocus == had[0]) return@onFocusChanged
            had[0] = state.hasFocus
            if (state.hasFocus) focused++ else { focused--; commit.value() }
        }
    }

    fun commitNow() = commit.value()
}

/** One [TextCommit] for a group of fields saved by [commit]; hiding the keyboard leaves the field. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberTextCommit(commit: () -> Unit): TextCommit {
    val current = rememberUpdatedState(commit)
    val focusManager = LocalFocusManager.current
    val texts = remember { TextCommit(current, focusManager) }
    val imeVisible = WindowInsets.isImeVisible
    var wasVisible by remember { mutableStateOf(imeVisible) }
    LaunchedEffect(imeVisible) {
        if (wasVisible && !imeVisible && texts.editing) focusManager.clearFocus()
        wasVisible = imeVisible
    }
    return texts
}
