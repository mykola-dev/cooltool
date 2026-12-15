package ds.cooltool

import android.content.Context
import ds.cooltool.overlay.PanelNotificationChannel
import ds.cooltool.sensors.setNotificationAutoDismiss
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Advanced › System UI › Hide CoolTool notifications (off by default): with Notification access, hide
 * Android's overlay and Wireless debugging notices and the panel's notification. Applied at process start, so it keeps
 * working after the process restarts; while off, the notification listener is not held for it.
 */
internal class NotificationAutoDismiss(context: Context) {
    private val app = context.applicationContext
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(app, File)
    private val mutable = MutableStateFlow(prefs.boolean(Key, false))
    val enabled: StateFlow<Boolean> = mutable.asStateFlow()

    init { apply(mutable.value) }

    fun set(on: Boolean) {
        prefs.edit { put(Key, on) }
        mutable.value = on
        apply(on)
    }

    private fun apply(on: Boolean) = setNotificationAutoDismiss(app, if (on) setOf(PanelNotificationChannel) else null)

    companion object {
        const val File = "notifications"
        private const val Key = "auto_dismiss"
    }
}
