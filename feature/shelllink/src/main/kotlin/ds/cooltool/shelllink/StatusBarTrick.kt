package ds.cooltool.shelllink

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Shell-side transaction. The journal survives helper death; never replace the user's baseline. */
internal class StatusBarTrick(
    private val journal: File,
    private val command: (List<String>) -> String,
) {
    private data class Baseline(val user: String, val values: List<String?>)
    private var baseline: Baseline? = load()
    private var applied = false

    @Synchronized fun setHidden(hidden: Boolean) {
        if (!hidden) {
            restore()
            return
        }
        if (applied) return
        if (baseline != null) restore()
        val user = command(listOf("am", "get-current-user")).trim()
        if (user.toIntOrNull()?.let { it >= 0 } != true) throw IOException("Could not identify Android user")
        val saved = Baseline(user, settings.map { (table, key) -> read(user, table, key) })
        save(saved)
        baseline = saved
        try {
            flags("none")
            flags("system-icons", "clock", "notification-icons")
            settings.forEachIndexed { index, (table, key) ->
                val value = if (index == 0) "immersive.status=*" else
                    (saved.values[index].orEmpty().split(',') + icons).filter { it.isNotEmpty() }.distinct().joinToString(",")
                write(user, table, key, value)
                if (read(user, table, key) != value) throw IOException("Android did not accept status bar settings")
            }
            applied = true
        } catch (failure: IOException) {
            try { restore() } catch (restoreFailure: IOException) { failure.addSuppressed(restoreFailure) }
            throw failure
        }
    }

    @Synchronized fun restore() {
        val saved = baseline ?: return
        applied = false
        // Try every restoration even if one OEM setting fails. Keep the journal until all succeed.
        var failure: IOException? = null
        settings.forEachIndexed { index, (table, key) ->
            try {
                write(saved.user, table, key, saved.values[index])
                if (read(saved.user, table, key) != saved.values[index]) throw IOException("Status bar restore was rejected")
            } catch (error: IOException) { failure = error }
        }
        try { flags("none") } catch (error: IOException) { failure = error }
        failure?.let { throw it }
        if (journal.exists() && !journal.delete()) throw IOException("Could not finish status bar restore")
        baseline = null
        applied = false
    }

    private fun flags(vararg flags: String) {
        command(listOf("cmd", "statusbar", "send-disable-flag") + flags)
    }

    private fun read(user: String, table: String, key: String): String? =
        command(listOf("settings", "--user", user, "get", table, key)).trimEnd('\r', '\n').takeUnless { it == "null" }

    private fun write(user: String, table: String, key: String, value: String?) {
        command(listOf("settings", "--user", user, if (value == null) "delete" else "put", table, key) + listOfNotNull(value))
    }

    private fun save(saved: Baseline) {
        val directory = journal.parentFile ?: throw IOException("Missing status bar state directory")
        if (!directory.exists() && !directory.mkdir()) throw IOException("Could not save status bar state")
        directory.setReadable(false, false)
        directory.setWritable(false, false)
        directory.setExecutable(false, false)
        directory.setReadable(true, true)
        directory.setWritable(true, true)
        directory.setExecutable(true, true)
        val properties = Properties().apply {
            setProperty("user", saved.user)
            saved.values.forEachIndexed { index, value -> value?.let { setProperty("value.$index", it) } }
        }
        val temporary = File(directory, "statusbar.tmp")
        temporary.outputStream().use { properties.store(it, null) }
        Files.move(temporary.toPath(), journal.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun load(): Baseline? {
        if (!journal.exists()) return null
        if (journal.length() > 65_536) throw IOException("Invalid status bar state")
        val properties = Properties().apply { journal.inputStream().use { load(it) } }
        val user = properties.getProperty("user")?.takeIf { it.toIntOrNull()?.let { id -> id >= 0 } == true }
            ?: throw IOException("Invalid status bar user")
        return Baseline(user, settings.indices.map { properties.getProperty("value.$it") })
    }

    private companion object {
        val settings = listOf("global" to "policy_control", "secure" to "icon_blacklist",
            "system" to "icon_blacklist", "global" to "icon_blacklist")
        val icons = listOf("battery", "clock", "time", "wifi", "mobile", "phone_signal", "data_connection",
            "vpn", "airplane", "hotspot", "alarm_clock", "volume", "headset", "wireless_headset",
            "bluetooth_handsfree_battery", "bluetooth", "location", "gps", "zen", "cast", "nfc",
            "micphone", "call_record", "privacy_mode", "sync_failing", "sync_active", "camera", "mute", "managed_profile")
    }
}
