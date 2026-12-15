package ds.cooltool

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ds.cooltool.access.runtime.OverlayAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/** The Advanced tab's Run on startup switch: start the panel after the phone boots or CoolTool updates. */
internal class RunOnStartup(context: Context) {
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(context, File)
    private val mutable = MutableStateFlow(prefs.boolean(Key, false))
    val enabled: StateFlow<Boolean> = mutable.asStateFlow()

    fun set(on: Boolean) {
        prefs.edit { put(Key, on) }
        mutable.value = on
    }

    companion object {
        const val File = "startup"
        private const val Key = "run_on_startup"
    }
}

/**
 * Starts the panel service after boot or an app update when Run on startup is on. Without
 * overlay access nothing starts; the app shows that state when opened.
 */
class StartupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as CoolToolApplication
        if (!app.runOnStartup.enabled.value || !OverlayAccess.check(app).granted) return
        Timber.d("Starting the panel on startup")
        app.panelControl.start()
    }
}
