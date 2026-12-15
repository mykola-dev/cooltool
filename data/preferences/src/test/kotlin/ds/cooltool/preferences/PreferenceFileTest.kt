package ds.cooltool.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PreferenceFileTest {
    private class Store : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val attempts = mutableListOf<Int?>()
        var failFirst = false

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            val next = transform(data.value)
            attempts += next[intPreferencesKey("n")]
            if (attempts.size == 1) {
                entered.complete(Unit)
                release.await()
                if (failFirst) throw IOException()
            }
            data.value = next
            return next
        }
    }

    @Test fun commitWaitsForPreviousEditAndDoesNotReplayTheCaller() = runTest {
        val store = Store()
        val file = PreferenceFile("test", store, this)
        file.load()
        var calls = 0
        file.edit { put("n", ++calls) }
        store.entered.await()
        val commit = async(start = CoroutineStart.UNDISPATCHED) { file.commit { put("n", 2) } }
        file.edit { put("n", 3) }
        assertEquals(3, file.int("n"))
        assertFalse(commit.isCompleted)
        assertEquals(listOf(1), store.attempts)
        store.release.complete(Unit)
        assertTrue(commit.await())
        assertTrue(file.commit { remove("n") })
        assertEquals(listOf(1, 2, 3, null), store.attempts)
        assertEquals(1, calls)
        assertNull(file.int("n"))
    }

    @Test fun failedCommitDoesNotLeakIntoLaterEditsOrEraseTheirValues() = runTest {
        val store = Store().apply { failFirst = true }
        val file = PreferenceFile("test", store, this)
        val failed = async { file.commit { put("n", 1); put("flag", true) } }
        store.entered.await()
        file.edit { put("n", 2) }
        store.release.complete(Unit)
        assertFalse(failed.await())
        assertFalse(file.boolean("flag", false))
        assertEquals(2, file.int("n"))
        assertTrue(file.commit { clear(); put("other", true) })
        assertEquals(listOf(1, 2, null), store.attempts)
        assertEquals(mapOf("other" to true), file.booleans())
        assertNull(file.int("n"))
    }
}
