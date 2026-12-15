package ds.cooltool.sensors

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import ds.cooltool.metrics.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.ExperimentalCoroutinesApi

class StorageMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.StorageAvailable, PanelMetric.StorageTotal)
    override fun frames(request: StateFlow<SourceRequest>) = pollingFrames(metrics, request) { options, at ->
        val path = if (options.storageVolume == "internal") app.filesDir else {
            options.storageVolume.removePrefix("external").toIntOrNull()
                ?.let { app.getExternalFilesDirs(null).getOrNull(it) }
        }
        if (path == null || !path.exists()) {
            metrics.associateWith { MetricSample.unavailable("Selected app-accessible volume is unmounted or absent", Brief.Unmounted) }
        } else {
            val stat = StatFs(path.absolutePath)
            val total = stat.totalBytes
            val available = stat.availableBytes
            val volume = app.getSystemService(StorageManager::class.java)?.getStorageVolume(path)
            val name = if (options.storageVolume == "internal") "Internal app volume" else
                volume?.getDescription(app) ?: options.storageVolume
            decodeStorage(available, total, at).mapValues { (_, sample) ->
                if (sample.state == SampleState.Ready) sample.copy(reason = name) else sample
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ClockMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.Clock)
    override fun frames(request: StateFlow<SourceRequest>) = callbackFlow {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { changes.trySend(Unit) }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        val settingsJob = launch { request.drop(1).collect { changes.trySend(Unit) } }
        val ticker = launch {
            while (isActive) {
                val options = request.value
                val wall = System.currentTimeMillis()
                // The pattern was validated when saved; the zone and locale are the phone's current ones.
                val text = ClockPatterns.formatter(options.clockPattern)?.withZone(java.time.ZoneId.systemDefault())
                    ?.format(java.time.Instant.ofEpochMilli(wall))
                trySend(mapOf(PanelMetric.Clock to if (text == null) MetricSample.unavailable("Invalid date/time pattern", Brief.Invalid)
                else MetricSample(
                    SampleState.Ready, MetricValue.Clock(wall, text, options.clockPattern),
                    sampledAtMillis = SystemClock.elapsedRealtime(),
                )))
                val interval = options.intervalMillis.coerceAtLeast(1_000)
                val wait = interval - wall.mod(interval)
                select<Unit> {
                    onTimeout(wait) {}
                    changes.onReceive {}
                }
            }
        }
        awaitClose { ticker.cancel(); settingsJob.cancel(); app.unregisterReceiver(receiver); changes.close() }
    }
}
