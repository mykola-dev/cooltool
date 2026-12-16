package ds.cooltool.metrics

import java.util.Locale

/** Which connections a network sensor counts. */
enum class NetworkChannel(val key: String, val title: String) {
    All("all", "All"), Mobile("mobile", "Mobile"), WiFi("wifi", "Wi-Fi");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/** What Data usage adds up: both directions, or one. */
enum class DataDirection(val key: String, val title: String) {
    Total("total", "Total"), Download("download", "Download"), Upload("upload", "Upload");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/**
 * The network sensors' own choices, kept per profile: Download, Upload and Data usage each have a
 * channel; Data usage also has a direction. The reset time of Data usage is not here: it is one
 * app-wide value, not part of a profile.
 */
data class NetworkSettings(
    val download: NetworkChannel = NetworkChannel.All,
    val upload: NetworkChannel = NetworkChannel.All,
    val dataUsage: NetworkChannel = NetworkChannel.All,
    val direction: DataDirection = DataDirection.Total,
) {
    fun channel(metric: PanelMetric): NetworkChannel = when (metric) {
        PanelMetric.NetworkRx -> download
        PanelMetric.NetworkTx -> upload
        PanelMetric.DataUsage -> dataUsage
        else -> NetworkChannel.All
    }

    fun withChannel(metric: PanelMetric, channel: NetworkChannel): NetworkSettings = when (metric) {
        PanelMetric.NetworkRx -> copy(download = channel)
        PanelMetric.NetworkTx -> copy(upload = channel)
        PanelMetric.DataUsage -> copy(dataUsage = channel)
        else -> this
    }

    val isDefault get() = this == NetworkSettings()
}

/** Sensors that have a Channel selector. */
val channelMetrics = listOf(PanelMetric.NetworkRx, PanelMetric.NetworkTx, PanelMetric.DataUsage)

/** What a network sample was read with. A change of any part is a new reading, published at once. */
data class NetworkRead(val channel: NetworkChannel, val direction: DataDirection? = null, val sinceMillis: Long? = null)

/** A [TrafficStats][android.net.TrafficStats] counter that the device does not support. */
const val CounterUnsupported = -1L

/**
 * The counter of one [channel] from the device-wide totals. Wi-Fi is everything that is not
 * mobile (so it also holds Ethernet, Bluetooth tethering and VPN tunnel traffic): the two totals
 * are read one after the other, so a tiny negative difference is clamped to zero. A counter the
 * device does not support makes every channel that needs it unsupported.
 */
fun channelCounter(channel: NetworkChannel, total: Long, mobile: Long): Long = when (channel) {
    NetworkChannel.All -> total
    NetworkChannel.Mobile -> mobile
    NetworkChannel.WiFi -> if (total < 0 || mobile < 0) CounterUnsupported else (total - mobile).coerceAtLeast(0)
}

/** Bytes received and sent on one connection type. */
data class ChannelBytes(val received: Long, val sent: Long) {
    operator fun plus(other: ChannelBytes) = ChannelBytes(received + other.received, sent + other.sent)
    /** Growth since [start]; a counter that shrank (history the system deleted) counts as none. */
    operator fun minus(start: ChannelBytes) =
        ChannelBytes((received - start.received).coerceAtLeast(0), (sent - start.sent).coerceAtLeast(0))
}

/** Both connection types' system totals over one window: what Data usage subtracts its start from. */
data class DataCounters(val mobile: ChannelBytes, val wifi: ChannelBytes) {
    operator fun minus(start: DataCounters) = DataCounters(mobile - start.mobile, wifi - start.wifi)
}

/**
 * How far before the start Data usage begins its window. The system keeps hour-long buckets and
 * prorates a bucket the window cuts, as if its traffic were spread evenly; a window starting inside
 * the open bucket would then take a growing share of traffic from before the start (megabytes a
 * second after streaming). A day back, every cut bucket is long closed and its share is constant.
 */
const val DataUsageAnchorMillis = 24L * 60 * 60 * 1000

/** The fixed window start for a Data usage start time. */
fun dataUsageAnchor(sinceMillis: Long): Long = (sinceMillis - DataUsageAnchorMillis).coerceAtLeast(0)

/** The bytes Data usage shows: the [channel] (All is Mobile plus Wi-Fi) in the chosen [direction]. */
fun dataUsageBytes(counters: DataCounters, channel: NetworkChannel, direction: DataDirection): Long =
    dataUsageBytes(counters.mobile, counters.wifi, channel, direction)

fun dataUsageBytes(mobile: ChannelBytes, wifi: ChannelBytes, channel: NetworkChannel, direction: DataDirection): Long {
    val bytes = when (channel) {
        NetworkChannel.All -> mobile + wifi
        NetworkChannel.Mobile -> mobile
        NetworkChannel.WiFi -> wifi
    }
    return when (direction) {
        DataDirection.Total -> bytes.received + bytes.sent
        DataDirection.Download -> bytes.received
        DataDirection.Upload -> bytes.sent
    }
}

/**
 * The time window Data usage asks the system for: from [sinceMillis] (the anchor or the start) to
 * [now]. A start in the future (the clock was set back) counts as now, so the window is never empty
 * or reversed.
 */
fun dataUsageWindow(sinceMillis: Long, nowMillis: Long): LongRange {
    val start = sinceMillis.coerceIn(0, nowMillis)
    return start..maxOf(nowMillis, start + 1)
}

/** A byte count as a number and its unit: B below 1 KiB, then KiB, MiB, GiB (also beyond 1024 GiB). */
fun byteParts(bytes: Double): Pair<Double, String> {
    val size = if (bytes.isFinite() && bytes > 0) bytes else 0.0
    return when {
        size < 1024.0 -> size to "B"
        size < 1024.0 * 1024 -> size / 1024 to "KiB"
        size < 1024.0 * 1024 * 1024 -> size / (1024.0 * 1024) to "MiB"
        else -> size / (1024.0 * 1024 * 1024) to "GiB"
    }
}

/** The value and unit of a byte count as panel text: whole B and KiB, one decimal of MiB, two of GiB. */
fun formatByteParts(bytes: Double, locale: Locale): Pair<String, String> {
    val (number, unit) = byteParts(bytes)
    val decimals = when (unit) { "MiB" -> 1; "GiB" -> 2; else -> 0 }
    return formatReadingNumber(number, locale, decimals) to unit
}

fun formatBytes(bytes: Double, locale: Locale): String = formatByteParts(bytes, locale).let { (number, unit) -> "$number $unit" }
