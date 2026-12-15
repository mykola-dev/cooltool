package ds.cooltool.access.runtime

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.withResumed
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Asks for accesses from one activity. Create it while the activity is being created: it
 * registers the result launchers. [request] shows the system dialog or settings page and returns
 * the state afterwards; a settings page is read again once the activity is back in the foreground.
 * Requests run one at a time.
 */
class AccessRequester(
    private val activity: ComponentActivity,
    private val manager: AccessManager,
    /** Opens CoolTool's own Shell Link screen. */
    private val openShellLink: () -> Unit,
) {
    private val lock = Mutex()
    private var runtimeResult: CompletableDeferred<Unit>? = null
    private var settingsResult: CompletableDeferred<Unit>? = null
    /** The access being asked for right now, null when no request is in flight in this activity. */
    var inFlight: Access? = null
        private set

    private val runtime = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        runtimeResult?.complete(Unit)
    }
    private val settings = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Settings pages report no reliable result code: the caller waits for resume and reads the grant.
        settingsResult?.complete(Unit)
    }

    /** Already granted: no dialog. Otherwise asks and returns the state after the user came back. */
    suspend fun request(access: Access): AccessState = lock.withLock {
        val handler = manager.handler(access)
        manager.refresh()
        val current = handler.check(activity)
        if (current != AccessState.Missing) return current
        inFlight = access
        try {
            when (val how = handler.request) {
                is AccessRequest.Runtime -> {
                    val done = CompletableDeferred<Unit>().also { runtimeResult = it }
                    runtime.launch(how.permissions.toTypedArray())
                    done.await()
                    manager.settle(access)
                }
                is AccessRequest.SettingsPage -> {
                    val done = CompletableDeferred<Unit>().also { settingsResult = it }
                    if (!launchFirst(how.intents(activity))) {
                        Timber.w("No system page to grant %s", access)
                        return AccessState.Unsupported(activity.getString(R.string.settings_page_unavailable))
                    }
                    done.await()
                    activity.lifecycle.withResumed { }
                    manager.settle(access)
                }
                AccessRequest.InApp -> {
                    openShellLink()
                    handler.check(activity)
                }
            }
        } finally {
            inFlight = null
        }
    }

    /** A tap on an Advanced entry: the system page for [access] (or CoolTool's own screen). Not a request. */
    fun openSettings(access: Access) {
        val handler = manager.handler(access)
        if (handler.request == AccessRequest.InApp) { openShellLink(); return }
        if (!startFirst(handler.settingsIntents(activity))) Timber.w("No system page for %s", access)
    }

    private fun launchFirst(intents: List<Intent>): Boolean = intents.any { intent ->
        try { settings.launch(intent); true } catch (_: ActivityNotFoundException) { false }
    }

    private fun startFirst(intents: List<Intent>): Boolean = intents.any { intent ->
        try { activity.startActivity(intent); true } catch (_: ActivityNotFoundException) { false }
    }
}
