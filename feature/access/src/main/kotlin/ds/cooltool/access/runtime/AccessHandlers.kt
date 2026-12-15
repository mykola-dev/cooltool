package ds.cooltool.access.runtime

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.shelllink.ShellLink
import ds.cooltool.shelllink.ShellLinkPhase
import ds.cooltool.shelllink.summary
import kotlinx.coroutines.delay

private fun Context.isGranted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun state(granted: Boolean) = if (granted) AccessState.Granted else AccessState.Missing

/** Display over other apps: the panel window. A settings page with no reliable result code. */
object OverlayAccess : AccessHandler(
    Access.Overlay, R.string.overlay, R.string.overlay_needed, CockpitIcon.Overlay,
    R.string.overlay_explanation, R.string.open_settings, critical = true,
) {
    override val request = AccessRequest.SettingsPage { context ->
        listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }

    override fun check(context: Context) = state(Settings.canDrawOverlays(context))

    override suspend fun settle(context: Context): AccessState {
        var current = check(context)
        // Oreo's Settings keeps overlays blocked until its permission page has stopped.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.O) {
            for (attempt in 1..10) {
                if (current.granted) break
                delay(100)
                current = check(context)
            }
        }
        return current
    }
}

/** Notifications: Stop actions in the shade and the Shell Link pairing code. A runtime permission from Android 13. */
object NotificationsAccess : AccessHandler(
    Access.Notifications, R.string.notifications, R.string.notifications_needed, CockpitIcon.Bell,
    R.string.notifications_explanation, R.string.allow,
) {
    override val request = AccessRequest.Runtime(
        if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
    )

    override fun check(context: Context) =
        state(Build.VERSION.SDK_INT < 33 || context.isGranted(Manifest.permission.POST_NOTIFICATIONS))

    override fun settingsIntents(context: Context) = listOf(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetails(context),
    )
}

/** Precise location: GNSS status. Approximate location is not enough. */
object PreciseLocationAccess : AccessHandler(
    Access.PreciseLocation, R.string.location, R.string.location_needed, CockpitIcon.Satellite,
    R.string.location_explanation, R.string.allow,
) {
    override val request = AccessRequest.Runtime(
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
    )

    override fun check(context: Context) = state(context.isGranted(Manifest.permission.ACCESS_FINE_LOCATION))
    override val restartsSources get() = true

    /** The GNSS source also reads whether the system GPS switch is on. */
    override fun environment(context: Context): Any? =
        context.getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER)
}

/** Phone state: the default SIM's signal bars. */
object PhoneStateAccess : AccessHandler(
    Access.PhoneState, R.string.phone, R.string.phone_needed, CockpitIcon.Phone,
    R.string.phone_explanation, R.string.allow,
) {
    override val request = AccessRequest.Runtime(listOf(Manifest.permission.READ_PHONE_STATE))
    override fun check(context: Context) = state(context.isGranted(Manifest.permission.READ_PHONE_STATE))
    override val restartsSources get() = true
}

/** Android calls RECORD_AUDIO the Microphone permission; all three Equalizer sources require it. */
object MicrophoneAccess : AccessHandler(
    Access.Microphone, R.string.microphone, R.string.microphone_needed, CockpitIcon.Speaker,
    R.string.microphone_explanation, R.string.allow,
) {
    override val request = AccessRequest.Runtime(listOf(Manifest.permission.RECORD_AUDIO))
    override fun check(context: Context) = state(context.isGranted(Manifest.permission.RECORD_AUDIO))
}

/**
 * Usage access: lets CoolTool read the system's network history (Data usage). The user turns it
 * on in Settings; some vendors ignore the package hint and show the whole list.
 */
object UsageAccess : AccessHandler(
    Access.UsageAccess, R.string.usage, R.string.usage_needed, CockpitIcon.Chart,
    R.string.usage_explanation, R.string.open_settings,
) {
    override val request = AccessRequest.SettingsPage { context ->
        listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        )
    }

    override fun check(context: Context): AccessState {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return AccessState.Missing
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return state(mode == AppOpsManager.MODE_ALLOWED)
    }

    override val restartsSources get() = true
}

/**
 * Notification access: lets the Notifications sensor see which notifications are active. The user
 * turns it on in Settings; Android Go (low-RAM) devices from Android 10 do not offer it. The
 * listener reads metadata only (app, flags, category), never a notification's text.
 */
object NotificationListenerAccess : AccessHandler(
    Access.NotificationListener, R.string.listener, R.string.listener_needed, CockpitIcon.Mail,
    R.string.listener_explanation, R.string.open_settings,
) {
    /** The listener service in `:sensors:android`; named here because that module depends on this one. */
    fun component(context: Context) = ComponentName(context.packageName, "ds.cooltool.sensors.NotificationCountService")

    override val request = AccessRequest.SettingsPage { context ->
        listOfNotNull(
            if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            else null,
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        )
    }

    override fun check(context: Context): AccessState {
        if (Build.VERSION.SDK_INT >= 29 && context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true) {
            return AccessState.Unsupported(context.getString(R.string.not_available))
        }
        val granted = if (Build.VERSION.SDK_INT >= 27) {
            context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component(context)) == true
        } else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        return state(granted)
    }

    override val restartsSources get() = true
}

/** Shell Link: ADB-level read access. Set up on its own screen, so the host activity opens it. */
class ShellLinkAccess(private val link: ShellLink) : AccessHandler(
    Access.ShellLink, R.string.shell_link_title, R.string.shell_link_needed, CockpitIcon.Code,
    R.string.shell_link_explanation, R.string.set_up,
) {
    override val request = AccessRequest.InApp

    override fun check(context: Context): AccessState {
        val phase = link.state.value.phase
        return when {
            phase == ShellLinkPhase.Unsupported -> AccessState.Unsupported(context.getString(phase.summary))
            phase == ShellLinkPhase.Running -> AccessState.Granted
            else -> AccessState.Missing
        }
    }

    override fun status(context: Context, state: AccessState) = context.getString(link.state.value.phase.summary)
}

/** Every handler, in the order the Advanced tab lists them. */
fun accessHandlers(shellLink: ShellLink): List<AccessHandler> = listOf(
    OverlayAccess, NotificationsAccess, PreciseLocationAccess, PhoneStateAccess, MicrophoneAccess,
    UsageAccess, NotificationListenerAccess, ShellLinkAccess(shellLink),
)
