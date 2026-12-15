package ds.cooltool.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.io.IOException

/**
 * One small app-state file (main process only) in Preferences DataStore, read from memory. [warm]
 * loads every file once while the splash screen shows; a read before that loads the file in place.
 * A write changes the in-memory values at once and is stored in order in the background.
 */
class PreferenceFile internal constructor(
    val name: String,
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    @Volatile private var snapshot: Preferences? = null
    private var persisted: Preferences? = null
    private val pending = ArrayDeque<Write>()

    private class Write(change: Editor.() -> Unit, val result: CompletableDeferred<Boolean>?) {
        private val changes = Editor().apply(change).operations.toList()
        fun applyTo(values: MutablePreferences) = changes.forEach { it(values) }
    }

    suspend fun load() {
        if (snapshot != null) return
        val stored = store.data.first()
        synchronized(lock) {
            if (snapshot == null) {
                persisted = stored
                snapshot = stored
            }
        }
    }

    private fun values(): Preferences = snapshot ?: runBlocking(Dispatchers.IO) { load(); snapshot!! }

    fun boolean(key: String, default: Boolean) = values()[booleanPreferencesKey(key)] ?: default
    fun int(key: String): Int? = values()[intPreferencesKey(key)]
    fun long(key: String): Long? = values()[longPreferencesKey(key)]
    fun string(key: String): String? = values()[stringPreferencesKey(key)]
    /** Every Boolean value of this file by key. */
    fun booleans(): Map<String, Boolean> =
        values().asMap().mapNotNull { (key, value) -> (value as? Boolean)?.let { key.name to it } }.toMap()

    /** Applies [change] to the values now and to the file in the background, in call order. */
    fun edit(change: Editor.() -> Unit) {
        values() // Loads outside the lock: loading takes it too.
        enqueue(Write(change, null))
    }

    /** Like [edit], but returns only once the file has it: false when it could not be stored. */
    suspend fun commit(change: Editor.() -> Unit): Boolean {
        try { load() } catch (_: IOException) { return false }
        val result = CompletableDeferred<Boolean>()
        enqueue(Write(change, result))
        return result.await()
    }

    // A single drain per file preserves order even while DataStore suspends.
    private fun enqueue(write: Write) {
        val start = synchronized(lock) {
            snapshot = snapshot!!.toMutablePreferences().also(write::applyTo)
            pending.addLast(write)
            pending.size == 1
        }
        if (start) scope.launch { drain() }
    }

    private suspend fun drain() {
        while (true) {
            val write = synchronized(lock) { pending.first() }
            val saved = try {
                store.edit { write.applyTo(it) }
            } catch (_: IOException) {
                Timber.w("App state write failed")
                null
            }
            val more = synchronized(lock) {
                pending.removeFirst()
                if (saved != null) persisted = saved
                else {
                    // Drop only the failed edit. Newer edits must remain visible.
                    snapshot = persisted!!.toMutablePreferences().also { values ->
                        pending.forEach { it.applyTo(values) }
                    }
                }
                pending.isNotEmpty()
            }
            write.result?.complete(saved != null)
            if (!more) return
        }
    }

    // Capture the values once. Caller code must never run again on the writer.
    class Editor internal constructor() {
        internal val operations = mutableListOf<(MutablePreferences) -> Unit>()
        fun put(key: String, value: Boolean) { operations += { it[booleanPreferencesKey(key)] = value } }
        fun put(key: String, value: Int) { operations += { it[intPreferencesKey(key)] = value } }
        fun put(key: String, value: Long) { operations += { it[longPreferencesKey(key)] = value } }
        fun put(key: String, value: String) { operations += { it[stringPreferencesKey(key)] = value } }
        /** Removes every value of the file. */
        fun clear() { operations += { it.clear() } }
        fun remove(key: String) {
            operations += { values ->
                values.asMap().keys.filter { it.name == key }.forEach { values.remove(it) }
            }
        }
    }

    companion object {
        private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val files = HashMap<String, PreferenceFile>()

        /** DataStore allows one instance per file and process. */
        fun of(context: Context, name: String): PreferenceFile = synchronized(files) {
            files.getOrPut(name) {
                val app = context.applicationContext
                val store = PreferenceDataStoreFactory.create(scope = writes) { app.preferencesDataStoreFile(name) }
                PreferenceFile(name, store, writes)
            }
        }

        /** Loads [names] so the first screen reads them from memory. */
        suspend fun warm(context: Context, names: Collection<String>) = coroutineScope {
            names.distinct().forEach { name -> launch { of(context, name).load() } }
        }
    }
}
