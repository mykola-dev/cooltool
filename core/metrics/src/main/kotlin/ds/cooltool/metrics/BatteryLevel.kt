package ds.cooltool.metrics

import kotlinx.coroutines.flow.Flow

/** Raw Android battery fields. Missing fields are distinct from a real zero. */
data class BatteryFrame(
    val level: Int?,
    val scale: Int?,
    val temperatureTenthsCelsius: Int? = null,
    val voltageMillivolts: Int? = null,
    val status: Int? = null,
    val plugged: Int? = null,
)

sealed interface BatteryLevel {
    data object Waiting : BatteryLevel
    data object Unavailable : BatteryLevel
    data class Ready(val percent: Int) : BatteryLevel
}

fun decodeBatteryLevel(frame: BatteryFrame): BatteryLevel {
    val level = frame.level ?: return BatteryLevel.Unavailable
    val scale = frame.scale ?: return BatteryLevel.Unavailable
    if (scale <= 0 || level !in 0..scale) return BatteryLevel.Unavailable
    // Round to nearest whole percent without overflowing at Int.MAX_VALUE.
    return BatteryLevel.Ready(((level * 100L + scale / 2) / scale).toInt())
}

fun interface BatterySource {
    /** A cold flow: collection owns registration. */
    fun frames(): Flow<BatteryFrame>
}
