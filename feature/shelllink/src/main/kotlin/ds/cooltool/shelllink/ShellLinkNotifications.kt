package ds.cooltool.shelllink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent

/**
 * The pairing code is typed into this notification from the shade, so the system pairing dialog
 * stays open (leaving it would cancel the code).
 */
internal class ShellLinkNotifications(private val context: Context, private val openApp: () -> Intent) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun builder(text: String): Notification.Builder {
        manager?.createNotificationChannel(NotificationChannel(Channel, context.getString(R.string.shell_link), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, openApp(), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, Channel)
            .setSmallIcon(R.drawable.ic_shell_link)
            .setContentTitle(context.getString(R.string.shell_link))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOnlyAlertOnce(false)
    }

    fun askForCode(error: String?) {
        val reply = PendingIntent.getBroadcast(context, 1,
            Intent(context, ShellLinkPairingReceiver::class.java).setAction(ShellLinkPairingReceiver.Submit),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val input = RemoteInput.Builder(ShellLinkPairingReceiver.CodeKey).setLabel(context.getString(R.string.pairing_code)).build()
        val action = Notification.Action.Builder(null, context.getString(R.string.enter_pairing_code), reply).addRemoteInput(input).build()
        val cancel = PendingIntent.getBroadcast(context, 2,
            Intent(context, ShellLinkPairingReceiver::class.java).setAction(ShellLinkPairingReceiver.Cancel),
            PendingIntent.FLAG_IMMUTABLE)
        post(builder(error ?: context.getString(R.string.pairing_instructions))
            .addAction(action)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.cancel), cancel).build())
            .setOngoing(true)
            .build())
    }

    fun progress(text: String) = post(builder(text).setOngoing(true).setProgress(0, 0, true).build())

    fun done(text: String) = post(builder(text).setAutoCancel(true).setTimeoutAfter(15_000).build())

    /** Automatic start failed; stays until tapped (opens CoolTool) or the next successful start. */
    fun failed(text: String) = post(builder(text).setAutoCancel(true).setOnlyAlertOnce(true).build())

    fun cancel() { manager?.cancel(Id) }

    private fun post(notification: Notification) {
        try { manager?.notify(Id, notification) } catch (_: SecurityException) { }
    }

    private companion object {
        const val Channel = "shell_link"
        const val Id = 41
    }
}
