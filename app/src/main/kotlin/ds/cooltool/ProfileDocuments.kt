package ds.cooltool

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import ds.cooltool.metrics.ProfileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Register in the same order on every activity creation, before the custom source picker. */
internal class ProfileDocuments(
    private val activity: ComponentActivity,
    private val showPage: (Int) -> Unit,
) {
    private val graph get() = activity.application as CoolToolApplication

    private val importProfile = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openDocument(uri)
    }
    private val restoreBackup = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openDocument(uri)
    }
    private fun openDocument(uri: Uri) = activity.lifecycleScope.launch {
        val text = try {
            withContext(Dispatchers.IO) {
                activity.contentResolver.openInputStream(uri)?.use { ProfileCodec.readText(it) }
                    ?: throw java.io.IOException("No document stream")
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            // The profile import reports the failure (unreadable, denied or too large).
            graph.profiles.importDocument { throw error }
            return@launch
        }
        if (withContext(Dispatchers.Default) { ProfileCodec.formatOf(text) } == ProfileCodec.BackupFormat) {
            showPage(1)
            graph.backup.openBackup { withContext(Dispatchers.Default) { ProfileCodec.decodeBackup(text) } }
        } else {
            showPage(0)
            graph.profiles.importDocument { withContext(Dispatchers.Default) { ProfileCodec.decode(text) } }
        }
    }

    private val saveBackup = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        graph.backup.finishBackup(writer(it))
    }
    private val exportProfile = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        graph.profiles.finishExport(writer(it))
    }

    private fun writer(uri: Uri?): (suspend (String) -> Unit)? {
        if (uri == null) return null
        val resolver = activity.application.contentResolver
        return { document ->
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")?.use { it.write(document.toByteArray(Charsets.UTF_8)) }
                    ?: throw java.io.IOException("No document stream")
            }
        }
    }

    private val documentTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
    fun openProfileDocument() {
        try {
            importProfile.launch(documentTypes)
        } catch (_: ActivityNotFoundException) {
            graph.profiles.pickerUnavailable()
        }
    }
    fun exportProfileDocument(id: String) {
        val name = graph.profiles.state.value.saved?.profiles?.firstOrNull { it.id == id }?.name ?: return
        if (!graph.profiles.prepareExport(id)) return
        try {
            exportProfile.launch("$name.json")
        } catch (_: ActivityNotFoundException) {
            graph.profiles.pickerUnavailable()
        }
    }
    fun openBackupDocument() {
        try {
            restoreBackup.launch(documentTypes)
        } catch (_: ActivityNotFoundException) {
            graph.backup.pickerUnavailable()
        }
    }
    fun saveBackupDocument() {
        if (!graph.backup.prepareBackup()) return
        try {
            saveBackup.launch("cooltool-backup-" + java.time.LocalDate.now() + ".json")
        } catch (_: ActivityNotFoundException) {
            graph.backup.finishBackup(null)
            graph.backup.pickerUnavailable()
        }
    }
}
