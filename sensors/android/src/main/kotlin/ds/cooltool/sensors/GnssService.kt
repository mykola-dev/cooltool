package ds.cooltool.sensors

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import ds.cooltool.access.runtime.PreciseLocationAccess
import ds.cooltool.metrics.Monitor
import ds.cooltool.metrics.PanelMetric
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import timber.log.Timber

interface GnssDependencies {
    val gnssSource: GnssMetricSource
    val monitor: Monitor
    fun openHomeIntent(): Intent
}

/** Runs while the attached panel shows the GNSS sensor (see CoolToolApplication); no background-location grant. */
class GnssService : Service() {
    private val graph get() = application as GnssDependencies
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lease: Job? = null
    private var activeLease: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Stop) { stopSelf(); return START_NOT_STICKY }
        if (!PreciseLocationAccess.check(this).granted) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("active_gnss", getString(R.string.gnss_channel), NotificationManager.IMPORTANCE_LOW),
            )
            val stop = PendingIntent.getService(this, 0, Intent(this, GnssService::class.java).setAction(Stop), PendingIntent.FLAG_IMMUTABLE)
            val home = PendingIntent.getActivity(this, 1, graph.openHomeIntent(), PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(this, "active_gnss")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(getString(R.string.gnss_title))
                .setContentText(getString(R.string.gnss_text))
                .setContentIntent(home).setOngoing(true)
                .addAction(0, getString(R.string.gnss_stop), stop).build()
            ServiceCompat.startForeground(this, 2, notification, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
            graph.gnssSource.active.value = true
            if (lease == null) lease = scope.launch {
                graph.monitor.inspect(PanelMetric.GnssSatellites).collect()
            }
            if (activeLease == null) activeLease = scope.launch { graph.gnssSource.activeState.collect { if (!it) stopSelf() } }
        } catch (_: SecurityException) {
            Timber.w("Location foreground service permission rejected")
            stopSelf()
        } catch (_: IllegalStateException) {
            Timber.w("Location foreground service start rejected")
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        graph.gnssSource.active.value = false
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object {
        const val Stop = "ds.cooltool.gnss.STOP"
    }
}
