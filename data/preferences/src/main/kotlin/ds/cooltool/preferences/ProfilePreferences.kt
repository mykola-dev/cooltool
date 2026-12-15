package ds.cooltool.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.profilePreferences by preferencesDataStore("profiles")

/** One file/transaction owns the active ID, all profile settings and the custom sensor library. */
class ProfilePreferences internal constructor(private val store: DataStore<Preferences>) : ProfileStore {
    constructor(context: Context) : this(context.applicationContext.profilePreferences)

    private val initialization = Mutex()
    private var initialized = false
    private val document = stringPreferencesKey("document_v1")

    /**
     * Every editor and controller collects this separately, and a live edit writes the whole
     * document several times a second. Decoding runs off the main thread, and one shared cache
     * ([decodeShared]) means each written document is decoded once, not once per collector.
     */
    override val profiles = flow {
        initialize()
        emitAll(store.data.map { decodeShared(it[document] ?: throw IOException("Missing profiles document")) })
    }.flowOn(Dispatchers.Default)

    private val decodeLock = Any()
    private var decoded: Pair<String, ProfileCollection>? = null

    /** The collection for [value]; the last document's (usually the same String instance) is reused. */
    private fun decodeShared(value: String): ProfileCollection = synchronized(decodeLock) {
        decoded?.let { (text, collection) -> if (text == value) return collection }
        decode(value).also { decoded = value to it }
    }

    /** DataStore runs the transform in the caller's context; encoding the whole document stays off the main thread. */
    override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection =
        withContext(Dispatchers.Default) { write(change) }

    override suspend fun replace(collection: ProfileCollection): ProfileCollection = withContext(Dispatchers.Default) {
        initialize()
        val encoded = ProfileCodec.encodeCollection(collection)
        store.edit { it[document] = encoded }
        collection
    }

    private suspend fun write(change: (ProfileCollection) -> ProfileCollection): ProfileCollection {
        initialize()
        var committed: ProfileCollection? = null
        store.edit { values ->
            val current = decodeShared(values[document] ?: throw IOException("Missing profiles document"))
            // Every profile keeps the same custom sensor library, whichever profile changed it.
            val next = change(current).withSharedLibrary(current)
            values[document] = ProfileCodec.encodeCollection(next)
            committed = next
        }
        // Return only after the durable edit, without a second fallible read.
        return checkNotNull(committed)
    }

    private suspend fun initialize() = initialization.withLock {
        if (initialized) return@withLock
        if (store.data.first()[document] != null) {
            // Decode/validate first; edit commits atomically and leaves malformed originals intact.
            store.edit { values ->
                val original = values[document] ?: throw IOException("Missing profiles document")
                val upgraded = ProfileCodec.encodeCollection(decodeShared(original))
                if (upgraded != original) values[document] = upgraded
            }
            initialized = true
            return@withLock
        }
        // A first start: the bundled ready-made profiles, Cool Tool active.
        val initial = DefaultProfiles.load()
        store.edit { if (it[document] == null) it[document] = ProfileCodec.encodeCollection(initial) }
        initialized = true
    }

    private fun decode(value: String): ProfileCollection = try {
        ProfileCodec.decodeCollection(value)
    } catch (error: IllegalArgumentException) {
        throw IOException("Profiles could not be decoded; original document retained.", error)
    } catch (error: IllegalStateException) {
        throw IOException("Profiles could not be decoded; original document retained.", error)
    } catch (error: NoSuchElementException) {
        throw IOException("Profiles could not be decoded; original document retained.", error)
    }
}
