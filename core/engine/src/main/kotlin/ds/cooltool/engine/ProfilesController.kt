package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

data class ProfilesState(
    val saved: ProfileCollection? = null,
    val busy: Boolean = false,
    val error: Problem? = null,
    val preview: ProfileCodec.Import? = null,
    val undoId: String? = null,
    val importedId: String? = null,
    val message: ProfilesMessage? = null,
)

/** A short confirmation after an import or export. */
enum class ProfilesMessage { Imported, Exported }

/** Main-confined actions. No operation here grants access, starts services, or restores runtime state. */
/**
 * [swatches] supplies the app palette spread over every sensor of a newly created profile;
 * an empty palette leaves sensor colors unassigned.
 */
class ProfilesController(
    private val store: ProfileStore, private val scope: CoroutineScope,
    private val swatches: () -> List<Long> = { emptyList() },
) {
    private val mutable = MutableStateFlow(ProfilesState())
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    private var exportDocument: String? = null

    init { load() }
    fun load() {
        loadJob?.cancel()
        mutable.value = state.value.copy(error = null)
        loadJob = scope.launch {
            try {
                store.profiles.collect { mutable.value = state.value.copy(saved = it) }
            } catch (_: IOException) {
                mutable.value = state.value.copy(error = ProblemKind.ProfilesNotLoaded())
            }
        }
    }

    /** A fresh profile that lists the shared custom sensors, off until the user places them. */
    fun create(name: String) = commit {
        val content = ProfileContent(PanelAppearance.fresh()).withCustomLibrary(it.customLibrary)
        it.add(name, content.copy(appearance = content.appearance.withDistributedColors(swatches()).withUnplacedSensorsDisabled()))
    }
    /** The copy shows the same shared custom sensors as its original. */
    fun duplicate(id: String, name: String) = commit { current ->
        current.add(name, current.profiles.first { it.id == id }.content)
    }
    fun rename(id: String, name: String) = commit { it.rename(id, name) }
    /** Reorders the list (drag and drop); a no-op move writes nothing. */
    fun move(id: String, index: Int) {
        val current = state.value.saved ?: return
        if (current.profiles.indexOfFirst { it.id == id } in setOf(-1, index)) return
        commit { it.move(id, index) }
    }
    fun delete(id: String) = commit(
        after = { mutable.value = state.value.copy(undoId = null, importedId = null) },
    ) { current ->
        val index = current.profiles.indexOfFirst { it.id == id }
        val successor = current.profiles.getOrNull(index + 1) ?: current.profiles.getOrNull(index - 1)
        current.delete(id, successor?.id)
    }

    fun select(id: String) {
        var previous: String? = null
        commit(after = { mutable.value = state.value.copy(undoId = previous) }) {
            previous = it.activeId.takeUnless { active -> active == id }
            it.select(id)
        }
    }
    fun undo() { state.value.undoId?.let(::select) }

    fun importDocument(read: suspend () -> ProfileCodec.Import) {
        if (state.value.busy) return
        mutable.value = state.value.copy(busy = true, error = null, preview = null, message = null)
        scope.launch {
            try {
                val preview = read()
                mutable.value = state.value.copy(preview = preview, busy = false)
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
    fun cancelImport() {
        if (!state.value.busy) mutable.value = state.value.copy(preview = null, error = null)
    }
    /** Keep the original name; only add a number when that name is already in use. */
    fun confirmImport() {
        val preview = state.value.preview ?: return
        val id = java.util.UUID.randomUUID().toString()
        commit(after = {
            mutable.value = state.value.copy(preview = null, importedId = id,
                message = ProfilesMessage.Imported)
        }) { current ->
            val names = current.profiles.map { it.name }
            val name = if (names.any { it.equals(preview.name, ignoreCase = true) })
                nextProfileName(preview.name, names) else preview.name
            // Sensors this device already has stay as they are here (the store keeps the library's);
            // new ones join the library but show nowhere until the user turns them on.
            val library = current.customLibrary
            val added = preview.content.appearance.registry.customSensors.map { it.id }.filter { it !in library }.toSet()
            current.add(name, preview.content.withCustomSensorsHidden(added), id)
        }
    }

    /** Snapshot before opening SAF; later edits cannot change the selected export. */
    fun prepareExport(id: String): Boolean {
        if (state.value.busy) return false
        val profile = state.value.saved?.profiles?.firstOrNull { it.id == id } ?: return false
        val document = ProfileCodec.export(profile)
        if (document.toByteArray(Charsets.UTF_8).size > ProfileCodec.MaxBytes) {
            fail(ProblemKind.ProfileTooLargeToExport())
            return false
        }
        exportDocument = document
        mutable.value = state.value.copy(busy = true, error = null, message = null)
        return true
    }
    fun finishExport(write: (suspend (String) -> Unit)?) {
        val document = exportDocument
        exportDocument = null
        if (write == null) {
            mutable.value = state.value.copy(busy = false)
            return
        }
        if (document == null) {
            fail(ProblemKind.ExportInterrupted())
            return
        }
        scope.launch {
            try {
                write(document)
                mutable.value = state.value.copy(busy = false, message = ProfilesMessage.Exported)
            } catch (_: IOException) {
                fail(ProblemKind.ExportIncomplete())
            } catch (_: SecurityException) {
                fail(ProblemKind.ExportDenied())
            }
        }
    }
    fun pickerUnavailable() {
        exportDocument = null
        unchanged(ProblemKind.PickerUnavailable())
    }

    private fun commit(after: () -> Unit = {}, change: (ProfileCollection) -> ProfileCollection) {
        if (state.value.busy || state.value.saved == null) return
        mutable.value = state.value.copy(busy = true, error = null, message = null)
        scope.launch {
            try {
                val saved = store.update(change)
                mutable.value = state.value.copy(saved = saved, busy = false)
                after()
            } catch (_: IOException) {
                fail(ProblemKind.ProfilesNotSaved())
            } catch (_: IllegalArgumentException) {
                fail(ProblemKind.InvalidProfileName(1, 80))
            } catch (_: NoSuchElementException) {
                fail(ProblemKind.ProfileGone())
            }
        }
    }
    private fun fail(problem: Problem) { mutable.value = state.value.copy(busy = false, error = problem) }
    private fun unchanged(problem: Problem) = fail(ProblemKind.ProfilesUnchanged(problem))
}
