package ds.cooltool.shelllink

import android.app.RemoteInput
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val Context.host get() = applicationContext as ShellLinkHost

/** Receives the pairing code typed into the notification. */
class ShellLinkPairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val link = context.host.shellLink
        when (intent.action) {
            Submit -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CodeKey)?.toString()
                ?.let(link::submitPairingCode)
            Cancel -> link.cancelPairing()
        }
    }

    companion object {
        const val Submit = "ds.cooltool.shelllink.SUBMIT_CODE"
        const val Cancel = "ds.cooltool.shelllink.CANCEL_PAIRING"
        const val CodeKey = "code"
    }
}

/** After boot or an app update (which ends the helper), start Shell Link again (once Wi-Fi is up for Wireless debugging). */
class ShellLinkBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ShellLinkStartJob.schedule(context)
        }
    }
}

/** Runs the automatic start under JobScheduler, which waits for Wi-Fi when Wireless debugging needs it. */
class ShellLinkStartJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val link = host.shellLink
        work = link.scope.launch {
            val ok = link.autostart()
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val Id = 4_101

        /** [keepPending]: leave an already queued start (and its retry backoff) alone. */
        fun schedule(context: Context, keepPending: Boolean = false) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (keepPending && scheduler.getPendingJob(Id) != null) return
            // Port 5555 is on loopback and needs no network; Wireless debugging needs Wi-Fi.
            val tcp = Build.VERSION.SDK_INT < 30 || ds.cooltool.preferences.PreferenceFile.of(context, ShellLink.File)
                .string(ShellLink.KeyTransport) == ShellLink.TransportTcp
            val job = JobInfo.Builder(Id, ComponentName(context, ShellLinkStartJob::class.java))
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            if (!tcp && Build.VERSION.SDK_INT >= 30) job.setRequiredNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build())
            scheduler.schedule(job.build())
        }
    }
}
