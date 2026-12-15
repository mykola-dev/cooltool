package ds.cooltool.custom

import android.content.Context
import android.content.Intent
import android.net.Uri
import ds.cooltool.metrics.CustomSourceKind
import ds.cooltool.metrics.ProfileCollection
import ds.cooltool.metrics.ProfileStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Owns persistable SAF read grants for custom document sources. A grant is kept while any
 * profile references it, or while a just-selected document waits for the live editor's save;
 * every other read grant this app holds is released. No reads happen here.
 */
class CustomDocumentGrants(context: Context, store: ProfileStore, scope: CoroutineScope) {
    private val resolver = context.applicationContext.contentResolver
    private var latest: ProfileCollection? = null
    private var pending: String? = null

    init {
        scope.launch {
            try {
                store.profiles.collect { collection ->
                    latest = collection
                    if (pending != null && pending in references(collection)) pending = null
                    reconcile()
                }
            } catch (_: IOException) { /* Profiles unreadable: keep every grant rather than guess. */ }
        }
    }

    /** Takes a persistable read grant; returns the location to bind, or null when Android refuses. */
    fun take(uri: Uri): String? = try {
        require(uri.scheme == "content")
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val previous = pending
        pending = uri.toString()
        if (previous != null && previous != pending) reconcile()
        pending
    } catch (_: Exception) { null }

    private fun references(collection: ProfileCollection) = collection.profiles
        .flatMap { it.content.appearance.registry.customSensors }
        .mapNotNull { it.binding?.takeIf { binding -> binding.kind == CustomSourceKind.Document }?.location }
        .toSet()

    private fun reconcile() {
        val collection = latest ?: return
        val keep = references(collection) + listOfNotNull(pending)
        resolver.persistedUriPermissions.filter { it.isReadPermission && it.uri.toString() !in keep }.forEach {
            try { resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* Already revoked by Android. */ }
        }
    }
}
