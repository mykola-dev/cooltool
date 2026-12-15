package ds.cooltool.shelllink

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StatusBarTrickTest {
    @get:Rule val temporary = TemporaryFolder()
    private val initial = mapOf("global/policy_control" to "immersive.navigation=apps",
        "secure/icon_blacklist" to "alarm_clock,custom_slot", "system/icon_blacklist" to "")
    private class Device(initial: Map<String, String>) {
        val values = initial.toMutableMap()
        val calls = mutableListOf<List<String>>()
        var reject: String? = null
        fun execute(args: List<String>): String {
            calls += args
            if (args.first() == "am") return "10\n"
            if (args.first() == "cmd") return ""
            assertEquals("10", args[2])
            val key = "${args[4]}/${args[5]}"
            if (args[3] != "get" && key == reject) throw IOException("Rejected")
            return when (args[3]) {
                "get" -> (values[key] ?: "null") + "\n"
                "put" -> { values[key] = args[6]; "" }
                "delete" -> { values.remove(key); "" }
                else -> error("Unexpected command")
            }
        }
    }

    private fun journal() = File(temporary.newFolder(), "statusbar.properties")

    @Test fun restoresExactValuesIncludingAbsentAndEmptyKeysAndPreservesExistingIcons() {
        val device = Device(initial)
        val journal = journal()
        val trick = StatusBarTrick(journal, device::execute)
        trick.setHidden(true)
        assertEquals("immersive.status=*", device.values["global/policy_control"])
        assertTrue(device.values.getValue("secure/icon_blacklist").contains("custom_slot"))
        assertTrue(journal.exists())
        trick.setHidden(true) // Resume must not overwrite the baseline.
        trick.setHidden(false)
        assertEquals(initial, device.values)
        assertFalse(journal.exists())
    }

    @Test fun newHelperRestoresJournalAfterOldHelperDies() {
        val device = Device(initial)
        val journal = journal()
        StatusBarTrick(journal, device::execute).setHidden(true)
        StatusBarTrick(journal, device::execute).restore()
        assertEquals(initial, device.values)
        assertFalse(journal.exists())
    }

    @Test fun rejectedWriteRollsBackOtherSettingsAndRetainsJournalUntilRestoreSucceeds() {
        val device = Device(initial)
        val journal = journal()
        val trick = StatusBarTrick(journal, device::execute)
        device.reject = "system/icon_blacklist"
        assertThrows(IOException::class.java) { trick.setHidden(true) }
        assertEquals(initial, device.values)
        assertTrue(journal.exists())
        device.reject = null
        trick.setHidden(true) // A partial failure must not be mistaken for an applied state.
        assertEquals("immersive.status=*", device.values["global/policy_control"])
        trick.restore()
        assertEquals(initial, device.values)
    }

    @Test fun restoreWithoutOwnedChangesNeverClearsOtherAppsSettingsOrFlags() {
        val device = Device(initial)
        StatusBarTrick(journal(), device::execute).restore()
        assertTrue(device.calls.isEmpty())
        assertEquals(initial, device.values)
    }
}
