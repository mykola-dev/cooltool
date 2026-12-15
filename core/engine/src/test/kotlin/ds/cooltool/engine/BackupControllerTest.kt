package ds.cooltool.engine

import ds.cooltool.metrics.*
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackupControllerTest {
    private val withPresets = ProfileContent(PanelAppearance.fresh()).withCustomPresets()

    private class Store(initial: ProfileCollection) : ProfileStore {
        override val profiles = MutableStateFlow(initial)
        var fail = false
        override suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection {
            if (fail) throw IOException("Injected write failure")
            profiles.value = change(profiles.value).withSharedLibrary(profiles.value)
            return profiles.value
        }
        override suspend fun replace(collection: ProfileCollection): ProfileCollection {
            if (fail) throw IOException("Injected write failure")
            profiles.value = collection
            return collection
        }
    }

    private class Settings(var value: AppSettings = AppSettings()) : AppSettingsStore {
        override fun read() = value
        override suspend fun write(settings: AppSettings) { value = settings }
    }

    @Test fun backupSnapshotsBeforeThePickerAndWritesOnce() = runTest {
        val store = Store(ProfileCollection("a", listOf(PanelProfile("a", "Everyday", content = withPresets))))
        val settings = Settings(AppSettings(runOnStartup = true))
        val controller = BackupController(store, settings, backgroundScope) { store.profiles.value }
        assertTrue(controller.prepareBackup())
        assertFalse("Busy until the picker returns", controller.prepareBackup())
        settings.value = AppSettings()
        var written: String? = null
        controller.finishBackup { written = it }
        runCurrent()
        assertEquals(BackupMessage.Saved, controller.state.value.message)
        assertTrue(ProfileCodec.decodeBackup(written!!).settings.runOnStartup)
    }

    @Test fun restoreReplacesEveryProfileTheLibraryAndSettingsOnlyAfterConfirm() = runTest {
        val backupText = ProfileCodec.exportBackup(
            ProfileCollection("x", listOf(
                PanelProfile("w", "Work", content = ProfileContent(PanelAppearance.fresh())),
                PanelProfile("x", "Night", content = ProfileContent(PanelAppearance.fresh())),
            )),
            AppSettings(swatches = listOf(0xFF000000L), homeAssistantAddress = "http://ha:8123"),
        )
        val store = Store(ProfileCollection("a", listOf(PanelProfile("a", "Everyday", content = withPresets))))
        val settings = Settings()
        val controller = BackupController(store, settings, backgroundScope) { store.profiles.value }
        val before = store.profiles.value
        controller.openBackup { ProfileCodec.decodeBackup(backupText) }
        runCurrent()
        assertNotNull(controller.state.value.preview)
        assertEquals(before, store.profiles.value)
        controller.cancelRestore()
        assertNull(controller.state.value.preview)
        assertEquals(AppSettings(), settings.value)

        controller.openBackup { ProfileCodec.decodeBackup(backupText) }
        runCurrent()
        controller.confirmRestore()
        runCurrent()
        val restored = store.profiles.value
        assertEquals(listOf("Work", "Night"), restored.profiles.map { it.name })
        assertEquals("Night", restored.active.name)
        assertTrue("The device's own custom sensors are replaced, not merged", restored.customLibrary.sensors.isEmpty())
        assertEquals("http://ha:8123", settings.value.homeAssistantAddress)
        assertEquals(BackupMessage.Restored, controller.state.value.message)
        assertNull(controller.state.value.preview)
    }

    @Test fun failedReadsAndWritesLeaveEverythingUnchanged() = runTest {
        val store = Store(ProfileCollection("a", listOf(PanelProfile("a", "Everyday"))))
        val settings = Settings()
        val controller = BackupController(store, settings, backgroundScope) { store.profiles.value }
        controller.openBackup { throw IOException("Injected read failure") }
        runCurrent()
        assertEquals(ProblemKind.ProfilesUnchanged, controller.state.value.error?.kind)
        controller.openBackup { ProfileCodec.decodeBackup(ProfileCodec.exportBackup(store.profiles.value, AppSettings(runOnStartup = true))) }
        runCurrent()
        store.fail = true
        val before = store.profiles.value
        controller.confirmRestore()
        runCurrent()
        assertEquals(ProblemKind.ProfilesNotSaved, controller.state.value.error?.kind)
        assertEquals(before, store.profiles.value)
        assertFalse("Settings are not restored over failed profiles", settings.value.runOnStartup)
    }
}
