package ds.cooltool.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import ds.cooltool.metrics.CustomLibrary
import ds.cooltool.metrics.CustomSensor
import ds.cooltool.metrics.MetricUnit
import ds.cooltool.metrics.PanelProfile
import ds.cooltool.metrics.ProfileCodec
import ds.cooltool.metrics.ProfileCollection
import ds.cooltool.metrics.ProfileContent
import ds.cooltool.metrics.customLibrary
import ds.cooltool.metrics.withCustomLibrary
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProfilePreferencesTest {
    private val key = stringPreferencesKey("document_v1")

    /** In-memory DataStore: a failing write leaves the stored document as it was. */
    private class Store(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        var failWrites = false
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            val next = transform(data.value)
            if (failWrites) throw IOException("disk full")
            data.value = next
            return next
        }
    }

    private fun sensor(title: String) = CustomSensor(title = title, shortLabel = "X", unit = MetricUnit.Scalar)
    private fun collection(vararg ids: String, library: CustomLibrary = CustomLibrary()) =
        ProfileCollection(ids.first(), ids.map { PanelProfile(it, it.replaceFirstChar(Char::uppercase),
            content = ProfileContent().withCustomLibrary(library)) })
    private fun stored(collection: ProfileCollection) =
        Store(mutablePreferencesOf(key to ProfileCodec.encodeCollection(collection)))

    private suspend inline fun expectIOException(block: () -> Unit) {
        try { block(); fail("Expected IOException") } catch (_: IOException) { }
    }

    @Test
    fun firstStartWritesTheReadyMadeProfilesAndLibrary() = runTest {
        val store = Store()
        val profiles = ProfilePreferences(store).profiles.first()
        assertEquals(ds.cooltool.metrics.DefaultProfiles.load(), profiles)
        assertEquals("cooltool", profiles.activeId)
        assertTrue(profiles.customLibrary.sensors.isNotEmpty())
        assertNotNull(store.data.value[key])
    }

    @Test
    fun anExistingDocumentIsReadBackUnchanged() = runTest {
        val saved = collection("home", "car")
        assertEquals(saved, ProfilePreferences(stored(saved)).profiles.first())
    }

    @Test
    fun aLibraryChangeInOneProfileReachesEveryProfile() = runTest {
        val store = stored(collection("home", "car"))
        val preferences = ProfilePreferences(store)
        val added = CustomLibrary(listOf(sensor("Fan")))
        val committed = preferences.update { current ->
            current.copy(profiles = current.profiles.map {
                if (it.id == "home") it.copy(content = it.content.withCustomLibrary(added)) else it
            })
        }
        committed.profiles.forEach { assertEquals(added, it.content.appearance.customLibrary()) }
        assertEquals(committed, preferences.profiles.first())
    }

    @Test
    fun replaceSwapsTheLibraryInsteadOfJoiningIt() = runTest {
        val local = CustomLibrary(listOf(sensor("Local")))
        val preferences = ProfilePreferences(stored(collection("home", library = local)))
        val restored = collection("restored", library = CustomLibrary(listOf(sensor("Backup"))))
        preferences.replace(restored)
        assertEquals(restored, preferences.profiles.first())
    }

    @Test
    fun aMalformedDocumentFailsAndIsRetained() = runTest {
        val store = Store(mutablePreferencesOf(key to "{not a profile"))
        val preferences = ProfilePreferences(store)
        expectIOException { preferences.profiles.first() }
        expectIOException { preferences.update { it } }
        assertEquals("{not a profile", store.data.value[key])
    }

    @Test
    fun aFailedWriteKeepsTheLastSavedProfiles() = runTest {
        val saved = collection("home", "car")
        val store = stored(saved)
        val preferences = ProfilePreferences(store)
        preferences.profiles.first()
        store.failWrites = true
        expectIOException { preferences.update { it.copy(activeId = "car") } }
        store.failWrites = false
        assertEquals(saved, preferences.profiles.first())
    }
}
