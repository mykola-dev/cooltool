package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class BackupCodecTest {
    private val content = ProfileContent(PanelAppearance.fresh()).withCustomPresets()
    private val collection = ProfileCollection("b", listOf(
        PanelProfile("a", "Everyday", revision = 4, content = content),
        PanelProfile("b", "Gaming", revision = 9, content = content.copy(
            sampling = content.sampling.copy(globalMillis = 2_000, storageVolume = "external1"),
            positions = PanelPositions(PanelPosition.of(.25, .75), PanelPosition.of(.5, .5)))),
    ))
    private val settings = AppSettings(
        sensorOrder = listOf("cpu_load", "battery_level"), swatches = listOf(0xFF112233L, 0x80FFFFFFL),
        hideCoolToolNotifications = true, runOnStartup = true, shellLinkAutoReconnect = false,
        homeAssistantAddress = "http://ha.local:8123", sections = mapOf("layout.measurements" to true),
    )

    @Test fun everyProfileTheLibraryAndAppSettingsRoundTrip() {
        val backup = ProfileCodec.decodeBackup(ProfileCodec.exportBackup(collection, settings))
        assertEquals(listOf("Everyday", "Gaming"), backup.profiles.map { it.name })
        assertEquals(1, backup.activeIndex)
        assertEquals(settings, backup.settings)
        assertEquals(collection.customLibrary, backup.profiles[1].content.appearance.customLibrary())
        assertEquals(collection.profiles[1].content.positions, backup.profiles[1].content.positions)
        assertEquals(2_000L, backup.profiles[1].content.sampling.globalMillis)
        assertEquals(collection.profiles[0].content.appearance, backup.profiles[0].content.appearance)
    }

    @Test fun identityRevisionsVolumeIndexesAndSecretsNeverTravel() {
        val text = ProfileCodec.exportBackup(collection, settings)
        assertFalse(text.contains("\"revision\""))
        assertFalse(text.contains("external1"))
        assertFalse(text.contains("token", ignoreCase = true))
        val restored = ProfileCodec.decodeBackup(text).collection()
        assertTrue(restored.profiles.none { it.id in setOf("a", "b") })
        assertEquals("Gaming", restored.active.name)
        assertTrue(restored.profiles.all { it.revision == 0L && it.content.sampling.storageVolume == "internal" })
    }

    @Test fun profilesAndBackupsAreToldApart() {
        val backup = ProfileCodec.exportBackup(collection, settings)
        val profile = ProfileCodec.export(collection.active)
        assertEquals(ProfileCodec.BackupFormat, ProfileCodec.formatOf(backup))
        assertEquals(ProfileCodec.ProfileFormat, ProfileCodec.formatOf(profile))
        assertNull(ProfileCodec.formatOf("not json"))
        assertThrows(ProfileDocumentException::class.java) { ProfileCodec.decodeBackup(profile) }
        assertThrows(ProfileDocumentException::class.java) { ProfileCodec.decode(backup) }
    }

    @Test fun unknownMissingAndInvalidFieldsAreRejected() {
        val text = ProfileCodec.exportBackup(collection, settings)
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decodeBackup(text.replace("\"runOnStartup\"", "\"surprise\""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decodeBackup(text.replace("\"activeProfile\": 1", "\"activeProfile\": 7"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decodeBackup(text.replace("\"schemaVersion\": ${ProfileCodec.CurrentVersion}", "\"schemaVersion\": 37"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decodeBackup(text.replace("\"cpu_load\"", "\"CPU LOAD\""))
        }
    }

    @Test fun oversizedBackupsAreRefusedBeforeParsing() {
        val huge = " ".repeat(ProfileCodec.BackupMaxBytes + 1)
        val error = assertThrows(ProfileDocumentException::class.java) {
            ProfileCodec.readText(huge.byteInputStream())
        }
        assertEquals(ProblemKind.BackupTooLarge, error.problem.kind)
    }
}
