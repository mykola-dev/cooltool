package ds.cooltool.sensors

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import ds.cooltool.access.Access
import ds.cooltool.metrics.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.*

class AmbientMetricSource(context: Context) : MetricSource {
    private val manager = context.applicationContext.getSystemService(SensorManager::class.java)
    override val metrics = setOf(PanelMetric.AmbientTemperature)
    override fun frames(request: StateFlow<SourceRequest>) = callbackFlow {
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)
        if (sensor == null) {
            trySend(mapOf(PanelMetric.AmbientTemperature to MetricSample.unavailable("No dedicated ambient-temperature sensor", Brief.NoSensor)))
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val value = event.values.firstOrNull()?.toDouble()
                val sample = decodeAmbientTemperature(
                    value, event.accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE, SystemClock.elapsedRealtime(),
                )
                trySend(mapOf(PanelMetric.AmbientTemperature to sample))
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
                    trySend(mapOf(PanelMetric.AmbientTemperature to MetricSample.unavailable("Ambient sensor reports unreliable accuracy", Brief.Unreliable)))
                }
            }
        }
        val registration = launch {
            request.map { it.intervals[PanelMetric.AmbientTemperature] ?: 2_000 }.distinctUntilChanged().collect { millis ->
                manager.unregisterListener(listener)
                val micros = (millis * 1_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                if (!manager.registerListener(listener, sensor, micros)) {
                    trySend(mapOf(PanelMetric.AmbientTemperature to MetricSample.unavailable("Ambient listener registration rejected", Brief.Rejected)))
                }
            }
        }
        awaitClose { registration.cancel(); manager.unregisterListener(listener) }
    }.buffer(Channel.CONFLATED)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CellMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.CellSignal)
    @Suppress("DEPRECATION")
    override fun frames(request: StateFlow<SourceRequest>) = subscriptions().flatMapLatest { subscription ->
      callbackFlow {
        val base = app.getSystemService(TelephonyManager::class.java)
        val manager = if (subscription >= 0) base?.createForSubscriptionId(subscription) else base
        if (manager == null || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            trySend(mapOf(PanelMetric.CellSignal to MetricSample.unavailable("No telephony hardware", Brief.NoSensor)))
            close()
            return@callbackFlow
        }
        var lastStrength: SignalStrength? = null
        var lastService: ServiceState? = null
        var settled = false
        fun send() {
            val service = lastService
            val registered = service?.state == ServiceState.STATE_IN_SERVICE ||
                (Build.VERSION.SDK_INT >= 30 && service?.networkRegistrationInfoList?.any { it.isRegistered } == true)
            val sample = try {
                when {
                    service == null -> MetricSample.waiting("Waiting for mobile service state")
                    !registered -> MetricSample.unavailable("No registered mobile service", Brief.NoSignal)
                    // Service state and signal strength arrive as separate callbacks after registration.
                    lastStrength == null && !settled -> MetricSample.waiting("Waiting for mobile signal level")
                    else -> decodeCellSignal(
                        manager.simState == TelephonyManager.SIM_STATE_READY, lastStrength?.level, SystemClock.elapsedRealtime(),
                    )
                }
            } catch (_: SecurityException) {
                MetricSample.missing(Access.PhoneState, "Android denied default-subscription signal access")
            }
            trySend(mapOf(PanelMetric.CellSignal to sample))
        }
        val unregister: () -> Unit
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val callback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener, TelephonyCallback.ServiceStateListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) { lastStrength = signalStrength; send() }
                    override fun onServiceStateChanged(serviceState: ServiceState) { lastService = serviceState; send() }
                }
                manager.registerTelephonyCallback(app.mainExecutor, callback)
                unregister = { manager.unregisterTelephonyCallback(callback) }
            } else {
                val listener = object : PhoneStateListener() {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) { lastStrength = signalStrength; send() }
                    override fun onServiceStateChanged(serviceState: ServiceState?) { lastService = serviceState; send() }
                }
                manager.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or PhoneStateListener.LISTEN_SERVICE_STATE)
                unregister = { manager.listen(listener, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: SecurityException) {
            trySend(mapOf(PanelMetric.CellSignal to MetricSample.missing(Access.PhoneState, "Android denied default-subscription signal access")))
            close()
            return@callbackFlow
        }
        launch {
            delay(SignalSettleMillis)
            settled = true
            send()
        }
        awaitClose { unregister() }
      }.buffer(Channel.CONFLATED)
    }

    @Suppress("DEPRECATION")
    private fun subscriptions() = callbackFlow {
        val manager = app.getSystemService(SubscriptionManager::class.java)
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() { trySend(SubscriptionManager.getDefaultSubscriptionId()) }
        }
        trySend(SubscriptionManager.getDefaultSubscriptionId())
        var registered = false
        if (manager != null) {
            try {
                if (Build.VERSION.SDK_INT >= 30) manager.addOnSubscriptionsChangedListener(app.mainExecutor, listener)
                else manager.addOnSubscriptionsChangedListener(listener)
                registered = true
            } catch (_: SecurityException) {
                // Signal callback reports its own access result; no subscription enumeration.
            }
        }
        awaitClose { if (registered) manager?.removeOnSubscriptionsChangedListener(listener) }
    }.distinctUntilChanged()
}
