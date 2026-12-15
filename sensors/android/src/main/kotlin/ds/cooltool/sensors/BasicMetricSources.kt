package ds.cooltool.sensors

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import ds.cooltool.metrics.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.IOException
import timber.log.Timber

class BatteryMetricSource(context: Context) : MetricSource {
    private val battery = BatteryBroadcastSource(context)
    override val metrics = setOf(
        PanelMetric.BatteryLevel, PanelMetric.BatteryTemperature, PanelMetric.BatteryVoltage,
        PanelMetric.BatteryStatus, PanelMetric.BatteryPlugged,
    )
    override fun frames(request: StateFlow<SourceRequest>) = battery.frames().map { frame ->
        val at = SystemClock.elapsedRealtime()
        val details = decodeBatteryDetails(frame)
        buildMap {
            put(PanelMetric.BatteryLevel, when (val level = decodeBatteryLevel(frame)) {
                BatteryLevel.Waiting -> MetricSample()
                BatteryLevel.Unavailable -> MetricSample.unavailable("Missing or invalid battery level/scale", Brief.BadData)
                is BatteryLevel.Ready -> MetricSample.number(level.percent.toDouble(), at)
            })
            put(PanelMetric.BatteryTemperature, details.temperatureCelsius.sample(at))
            put(PanelMetric.BatteryVoltage, details.voltageVolts.sample(at))
            put(PanelMetric.BatteryStatus, when (val state = details.charging) {
                Reading.Waiting -> MetricSample()
                Reading.Unavailable -> MetricSample.unavailable("Charging status not reported", Brief.NotReported)
                is Reading.Ready -> MetricSample.label(when (state.value) {
                    ChargingState.Charging -> "Charging"
                    ChargingState.Discharging -> "Discharging"
                    ChargingState.NotCharging -> "Not charging"
                    ChargingState.Full -> "Full"
                }, at, positive = state.value == ChargingState.Charging)
            })
            put(PanelMetric.BatteryPlugged, when (frame.plugged) {
                null -> MetricSample.unavailable("Power connection not reported", Brief.NotReported)
                0 -> MetricSample.label("Unplugged", at)
                BatteryManager.BATTERY_PLUGGED_AC -> MetricSample.label("AC", at)
                BatteryManager.BATTERY_PLUGGED_USB -> MetricSample.label("USB", at)
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> MetricSample.label("Wireless", at)
                8 -> MetricSample.label("Dock", at)
                else -> MetricSample.unavailable("Unknown power connection", Brief.Unsupported)
            })
        }
    }
}

private fun Reading<Double>.sample(at: Long) = when (this) {
    Reading.Waiting -> MetricSample()
    Reading.Unavailable -> MetricSample.unavailable("Battery field not reported or invalid", Brief.NotReported)
    is Reading.Ready -> MetricSample.number(value, at)
}

class MemoryMetricSource(context: Context) : MetricSource {
    private val memory = AndroidMemorySource(context)
    private val source = MemoryMethodSource({ method ->
        when (method) {
            MemoryMethod.Android -> memory.read()
            MemoryMethod.FreeCached -> try {
                File("/proc/meminfo").bufferedReader().use { reader ->
                    val buffer = CharArray(65_537)
                    var count = 0
                    while (count < buffer.size) {
                        val read = reader.read(buffer, count, buffer.size - count)
                        if (read < 0) break
                        count += read
                    }
                    parseFreeCachedMemory(String(buffer, 0, count))
                }
            } catch (_: IOException) {
                Timber.d("RAM proc source unreadable")
                null
            } catch (_: SecurityException) {
                Timber.d("RAM proc source denied")
                null
            }
        }
    }, AndroidMonotonicClock)
    override val metrics = source.metrics
    override fun frames(request: StateFlow<SourceRequest>) = source.frames(request).flowOn(Dispatchers.IO)
}

class CurrentMetricSource(context: Context) : MetricSource {
    private val current = AndroidCurrentNowSource(context)
    override val metrics = setOf(PanelMetric.BatteryCurrent)
    override fun frames(request: StateFlow<SourceRequest>) = pollingFrames(metrics, request) { _, at ->
        mapOf(PanelMetric.BatteryCurrent to current.read(at))
    }
}
