package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The app settings outside profiles, kept by the app in its own preference files. */
interface AppSettingsStore {
    fun read(): AppSettings
    /** Applies every value; the Home Assistant token and other device-bound state stay as they are. */
    suspend fun write(settings: AppSettings)
}

data class BackupState(
    val busy: Boolean = false,
    val error: Problem? = null,
    /** A read backup waiting for Restore or Cancel. */
    val preview: Backup? = null,
    val message: BackupMessage? = null,
)

/** A short confirmation after a backup or a restore. */
enum class BackupMessage { Saved, Restored }

/**
 * Profiles › Backup: one document with every profile, the custom sensor library and the app
 * settings ([ProfileCodec.exportBackup]); Restore replaces all of them. Main-confined. Nothing
 * here grants access, starts services or restores runtime state.
 */
class BackupController(
    private val store: ProfileStore,
    private val settings: AppSettingsStore,
    private val scope: CoroutineScope,
    /** The saved profiles now (null before they load). */
    private val saved: () -> ProfileCollection?,
) {
    private val mutable = MutableStateFlow(BackupState())
    val state = mutable.asStateFlow()
    private var document: String? = null

    /** Snapshot before opening SAF; later edits cannot change the written backup. */
    fun prepareBackup(): Boolean {
        if (state.value.busy) return false
        val collection = saved() ?: return false
        val text = ProfileCodec.exportBackup(collection, settings.read())
        if (text.toByteArray(Charsets.UTF_8).size > ProfileCodec.BackupMaxBytes) {
            fail(ProblemKind.BackupTooLarge(ProfileCodec.BackupMaxBytes / 1024))
            return false
        }
        document = text
        mutable.value = state.value.copy(busy = true, error = null, message = null)
        return true
    }

    /** [write] is null when the user closed the picker. */
    fun finishBackup(write: (suspend (String) -> Unit)?) {
        val text = document
        document = null
        if (write == null) {
            mutable.value = state.value.copy(busy = false)
            return
        }
        if (text == null) {
            fail(ProblemKind.ExportInterrupted())
            return
        }
        scope.launch {
            try {
                write(text)
                mutable.value = state.value.copy(busy = false, message = BackupMessage.Saved)
            } catch (_: IOException) {
                fail(ProblemKind.ExportIncomplete())
            } catch (_: SecurityException) {
                fail(ProblemKind.ExportDenied())
            }
        }
    }

    /** Reads a backup for the preview; nothing changes until [confirmRestore]. */
    fun openBackup(read: suspend () -> Backup) {
        if (state.value.busy) return
        mutable.value = state.value.copy(busy = true, error = null, preview = null, message = null)
        scope.launch {
            try {
                mutable.value = state.value.copy(preview = read(), busy = false)
            } catch (_: IOException) {
                unchanged(ProblemKind.DocumentUnreadable())
            } catch (_: SecurityException) {
                unchanged(ProblemKind.DocumentAccessDenied())
            } catch (error: ProfileDocumentException) {
                unchanged(error.problem)
            } catch (_: IllegalArgumentException) {
                unchanged(ProblemKind.InvalidProfile())
            } catch (_: IllegalStateException) {
                unchanged(ProblemKind.InvalidProfileFields())
            } catch (_: NoSuchElementException) {
                unchanged(ProblemKind.MissingProfileFields())
            }
        }
    }

    fun cancelRestore() {
        if (!state.value.busy) mutable.value = state.value.copy(preview = null, error = null)
    }

    /** Replaces every profile, the library and the app settings with the previewed backup. */
    fun confirmRestore() {
        val backup = state.value.preview ?: return
        if (state.value.busy) return
        mutable.value = state.value.copy(busy = true, error = null, message = null)
        scope.launch {
            try {
                store.replace(backup.collection())
            } catch (_: IOException) {
                fail(ProblemKind.ProfilesNotSaved())
                return@launch
            }
            settings.write(backup.settings)
            mutable.value = state.value.copy(busy = false, preview = null, message = BackupMessage.Restored)
        }
    }

    fun pickerUnavailable() {
        document = null
        fail(ProblemKind.PickerUnavailable())
    }

    private fun fail(problem: Problem) { mutable.value = state.value.copy(busy = false, error = problem) }
    private fun unchanged(problem: Problem) = fail(ProblemKind.ProfilesUnchanged(problem))
}
