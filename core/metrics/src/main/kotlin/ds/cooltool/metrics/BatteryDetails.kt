package ds.cooltool.metrics

/** Missing or unsupported fields never masquerade as a measured zero. */
sealed interface Reading<out T> {
    data object Waiting : Reading<Nothing>
    data object Unavailable : Reading<Nothing>
    data class Ready<T>(val value: T) : Reading<T>
}

enum class ChargingState { Charging, Discharging, NotCharging, Full }

data class BatteryDetails(
    val temperatureCelsius: Reading<Double> = Reading.Waiting,
    val voltageVolts: Reading<Double> = Reading.Waiting,
    val charging: Reading<ChargingState> = Reading.Waiting,
)

fun decodeBatteryDetails(frame: BatteryFrame) = BatteryDetails(
    // Android reports tenths of °C. Zero and negative temperatures are valid.
    temperatureCelsius = frame.temperatureTenthsCelsius
        ?.let { Reading.Ready(it / 10.0) } ?: Reading.Unavailable,
    voltageVolts = frame.voltageMillivolts?.takeIf { it > 0 }
        ?.let { Reading.Ready(it / 1000.0) } ?: Reading.Unavailable,
    // Public BatteryManager status values; keep Android out of the pure model.
    charging = when (frame.status) {
        2 -> Reading.Ready(ChargingState.Charging)
        3 -> Reading.Ready(ChargingState.Discharging)
        4 -> Reading.Ready(ChargingState.NotCharging)
        5 -> Reading.Ready(ChargingState.Full)
        else -> Reading.Unavailable
    },
)
