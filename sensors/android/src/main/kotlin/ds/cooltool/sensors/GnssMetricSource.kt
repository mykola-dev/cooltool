package ds.cooltool.sensors

import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.PreciseLocationAccess
import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class GnssMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    internal val active = MutableStateFlow(false)
    val activeState = active.asStateFlow()
    /** The visible GNSS sensor page requests GPS while it has demand; the list only observes. */
    val foreground = MutableStateFlow(false)
    override val metrics = setOf(PanelMetric.GnssSatellites)
    override fun frames(request: StateFlow<SourceRequest>) = combine(active, foreground) { session, visible ->
        session || visible
    }.distinctUntilChanged().flatMapLatest { startUpdates ->
        callbackFlow {
            val manager = app.getSystemService(LocationManager::class.java)
            fun send(sample: MetricSample) { trySend(mapOf(PanelMetric.GnssSatellites to sample)) }
            if (!PreciseLocationAccess.check(app).granted) {
                if (startUpdates) active.value = false
                send(MetricSample.missing(Access.PreciseLocation, "Precise location permission required; approximate access is insufficient"))
                close()
                return@callbackFlow
            }
            if (manager == null || !manager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                if (startUpdates) active.value = false
                send(MetricSample.unavailable("No GPS/GNSS provider", Brief.NoSensor))
                close()
                return@callbackFlow
            }
            if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                if (startUpdates) active.value = false
                send(MetricSample.unavailable("System location/GPS is off", Brief.Off))
                close()
                return@callbackFlow
            }
            val callback = object : GnssStatus.Callback() {
                override fun onSatelliteStatusChanged(status: GnssStatus) {
                    send(decodeGnss((0 until status.satelliteCount).count(status::usedInFix), status.satelliteCount, SystemClock.elapsedRealtime()))
                }
                override fun onStopped() { send(MetricSample.waiting("GNSS stopped; waiting for activity")) }
            }
            val listener = object : LocationListener {
                // Requesting GPS produces status frames. Coordinates are deliberately discarded.
                override fun onLocationChanged(location: Location) = Unit
                override fun onProviderDisabled(provider: String) {
                    send(MetricSample.unavailable("System GPS is off", Brief.Off))
                    if (startUpdates) active.value = false
                }
                override fun onProviderEnabled(provider: String) { send(MetricSample.waiting("Waiting for GNSS activity")) }
                @Deprecated("Legacy callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            }
            var registered = false
            try {
                registered = manager.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
                if (!registered) {
                    if (startUpdates) active.value = false
                    send(MetricSample.unavailable("GNSS status registration rejected", Brief.Rejected))
                    close()
                    return@callbackFlow
                }
                send(MetricSample.waiting(if (startUpdates) "Active GNSS: waiting for satellites" else "Observe mode: waiting for GNSS activity from another app"))
            } catch (_: SecurityException) {
                if (startUpdates) active.value = false
                if (registered) manager.unregisterGnssStatusCallback(callback)
                manager.removeUpdates(listener)
                send(MetricSample.missing(Access.PreciseLocation, "GNSS denied; background observation may be restricted"))
                close()
                return@callbackFlow
            } catch (_: RuntimeException) {
                if (startUpdates) active.value = false
                if (registered) manager.unregisterGnssStatusCallback(callback)
                manager.removeUpdates(listener)
                send(MetricSample.unavailable("GNSS provider changed or rejected registration", Brief.Rejected))
                close()
                return@callbackFlow
            }
            val updates = if (startUpdates) launch {
                request.map { (it.intervals[PanelMetric.GnssSatellites] ?: 2_000).coerceAtLeast(1_000) }
                    .distinctUntilChanged().collect { interval ->
                        manager.removeUpdates(listener)
                        try {
                            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0f, listener, Looper.getMainLooper())
                        } catch (_: SecurityException) {
                            send(MetricSample.missing(Access.PreciseLocation, "Active GPS updates denied"))
                            active.value = false
                        } catch (_: IllegalArgumentException) {
                            send(MetricSample.unavailable("GPS provider became unavailable", Brief.NoSignal))
                            active.value = false
                        }
                    }
            } else null
            awaitClose {
                updates?.cancel()
                manager.unregisterGnssStatusCallback(callback)
                manager.removeUpdates(listener)
            }
        }.buffer(Channel.CONFLATED)
    }
}
