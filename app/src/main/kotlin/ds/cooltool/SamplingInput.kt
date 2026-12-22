package ds.cooltool

import ds.cooltool.metrics.MaxIntervalMillis
import ds.cooltool.metrics.MaxNetworkIntervalMillis

/** Invalid/incomplete text stays local; it never becomes a zero or a saved interval. */
/** Vernier stops for refresh intervals (ms), 0.25 s – [maximum]; [current] is inserted if off-grid. */
internal fun intervalStops(current: Long, maximum: Long = MaxIntervalMillis): List<Long> =
    (IntervalStops.filter { it <= maximum } + current.coerceIn(IntervalStops.first(), maximum)).distinct().sorted()

private val IntervalStops = listOf(
    250L, 500, 750, 1_000, 1_500, 2_000, 3_000, 4_000, 5_000, 7_500, 10_000, 15_000, 20_000, 30_000, 45_000,
    60_000, 90_000, 120_000, 180_000, 300_000, MaxIntervalMillis,
    900_000, 1_200_000, 1_800_000, 2_700_000, MaxNetworkIntervalMillis,
)

/** "0.25 s", "2 s", "7.5 s", "1.5 min", "1 h", "24 h". */
internal fun formatInterval(millis: Long): String {
    fun trim(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString().trimEnd('0').trimEnd('.')
    return when {
        millis >= 3_600_000 && millis % 3_600_000 == 0L -> "${millis / 3_600_000} h"
        millis >= 60_000 -> "${trim(millis / 60_000.0)} min"
        else -> "${trim(millis / 1000.0)} s"
    }
}

internal fun parseIntervalSeconds(input: String): Long? =
    input.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.25..MaxIntervalMillis / 1000.0 }?.let { (it * 1000).toLong() }
