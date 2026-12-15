package ds.cooltool.access.runtime

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.cockpit.icon.CockpitIcon

/** How the user is asked for one [Access]. */
sealed interface AccessRequest {
    /** The system permission dialog. */
    data class Runtime(val permissions: List<String>) : AccessRequest
    /** A system settings page; the first of [intents] that the device can open is used. */
    data class SettingsPage(val intents: (Context) -> List<Intent>) : AccessRequest
    /** A screen of CoolTool itself, opened by the host activity. */
    data object InApp : AccessRequest
}

/**
 * Everything the app knows about one [Access]: how to check it, how to ask for it, and the words
 * and icon the UI uses. Adding an access is one handler and one [Access] entry.
 */
abstract class AccessHandler(
    val access: Access,
    @StringRes val title: Int,
    /** The sensor page's box title when this access is missing. */
    @StringRes val needsTitle: Int,
    val icon: CockpitIcon,
    /** One line: what CoolTool does with it. */
    @StringRes val explanation: Int,
    /** The button that asks: Allow, Open settings or Set up. */
    @StringRes val actionLabel: Int,
    /** The panel cannot work at all without it (shown critical, not just dimmed). */
    val critical: Boolean = false,
) {
    abstract val request: AccessRequest

    /** The current grant, read now: a user can revoke it at any moment. */
    abstract fun check(context: Context): AccessState

    /** Read again after a settings page closed; overlay needs to wait a moment on Android 8.0. */
    open suspend fun settle(context: Context): AccessState = check(context)

    /** Words for the Advanced tab's status line. */
    open fun status(context: Context, state: AccessState): String = when (state) {
        AccessState.Granted -> context.getString(R.string.allowed)
        AccessState.Missing -> context.getString(R.string.not_allowed)
        is AccessState.Unsupported -> state.reason
    }

    /** True when sources must start again after the grant changes (they stop on a missing access). */
    open val restartsSources: Boolean get() = false

    /** A non-permission condition the readings depend on; a change counts as an access change. */
    open fun environment(context: Context): Any? = null

    /** The system pages that show this access, for a tap on its Advanced entry. */
    open fun settingsIntents(context: Context): List<Intent> = when (val how = request) {
        is AccessRequest.SettingsPage -> how.intents(context)
        else -> listOf(appDetails(context))
    }
}

internal fun appDetails(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
