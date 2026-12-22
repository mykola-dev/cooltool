package ds.cooltool.metrics

import kotlinx.coroutines.flow.Flow

/** The longest configurable refresh interval, 10 minutes; see [MaxNetworkIntervalMillis] for network sensors. */
const val MaxIntervalMillis = 600_000L

/** The longest interval of a sensor read over the network (HTTP, Home Assistant), 1 hour. */
const val MaxNetworkIntervalMillis = 3_600_000L

/** The shortest Process run interval, 5 s: each run starts a system program. */
const val MinProcessMillis = 5_000L

/** The Process run interval new profiles start with, 10 s. */
const val DefaultProcessMillis = 10_000L

/** The shortest interval of a network sensor, 1 s. */
const val MinNetworkMillis = 1_000L

/** The Network interval new profiles start with, 1 minute. */
const val DefaultNetworkMillis = 60_000L

sealed interface RefreshRate {
    data object Global : RefreshRate
    data object Recommended : RefreshRate
    data class Custom(val millis: Long) : RefreshRate {
        init { require(millis in 250..MaxNetworkIntervalMillis) }
    }
}

data class SamplingSettings(
    val globalMillis: Long = 2_000,
    val overrides: Map<PanelMetric, RefreshRate> = emptyMap(),
    val cpuPolicy: String = "policy0",
    val storageVolume: String = "internal",
    /** The date/time sensor's `java.time` pattern; its text is the sensor's value. */
    val clockPattern: String = DefaultClockPattern,
    val cpuMethod: CpuMethod = CpuMethod.KernelTime,
    val cpuShowRaw: Boolean = true, // Native units by default.
    val memoryMethod: MemoryMethod = MemoryMethod.Android,
    val diskMethod: DiskMethod = DiskMethod.PagingCounters,
    val network: NetworkSettings = NetworkSettings(),
    /** One interval for every sensor whose reading runs a system program, see [MetricDescriptor.runsPrograms]. */
    val processMillis: Long = DefaultProcessMillis,
    /** The Notifications sensor's count and filters. */
    val notifications: NotificationSettings = NotificationSettings(),
    /** What Global means for sensors read over the network, see [MetricDescriptor.network]. */
    val networkMillis: Long = DefaultNetworkMillis,
) {
    init {
        require(globalMillis in 250..MaxIntervalMillis)
        require(processMillis in MinProcessMillis..MaxIntervalMillis)
        require(networkMillis in MinNetworkMillis..MaxNetworkIntervalMillis)
        require(cpuPolicy.matches(Regex("policy[0-9]+")))
        require(storageVolume == "internal" || storageVolume.matches(Regex("external[0-9]+")))
        require(ClockPatterns.isValid(clockPattern)) { "Invalid date/time pattern." }
    }
    fun selection(metric: PanelMetric) = overrides[metric] ?: RefreshRate.Global
    /** The interval a sensor on Global follows: network sensors have their own. */
    fun globalMillis(metric: PanelMetric, registry: SensorRegistry): Long =
        if (metric in registry && registry[metric].network) networkMillis else globalMillis
    fun requestedMillis(metric: PanelMetric): Long = requestedMillis(metric, SensorRegistry.BuiltIn)
    fun requestedMillis(metric: PanelMetric, registry: SensorRegistry): Long =
        // A per-sensor interval stored for a member stays in storage but is ignored.
        if (metric in registry && registry[metric].runsPrograms) processMillis else when (val rate = selection(metric)) {
        RefreshRate.Global -> globalMillis(metric, registry)
        RefreshRate.Recommended -> if (metric == PanelMetric.CpuSystem) cpuMethod.recommendedMillis else registry[metric].recommendedMillis
        is RefreshRate.Custom -> rate.millis
    }
    fun effectiveMillis(metric: PanelMetric) = effectiveMillis(metric, SensorRegistry.BuiltIn)
    fun effectiveMillis(metric: PanelMetric, registry: SensorRegistry) =
        requestedMillis(metric, registry).coerceAtLeast(
            when {
                metric in registry && registry[metric].runsPrograms -> MinProcessMillis
                metric == PanelMetric.CpuSystem -> maxOf(MetricCatalog[metric].minimumMillis, cpuMethod.minimumMillis)
                else -> registry[metric].minimumMillis
            },
        // A long interval kept from a network source does not outlive a switch to a local one.
        ).coerceAtMost(if (metric in registry) registry[metric].maximumMillis else MaxIntervalMillis)
}

/** The clock's pattern when a profile has none: 24-hour time with seconds. */
const val DefaultClockPattern = "HH:mm:ss"

/** Date/time patterns: `java.time` letters, quoted literals; presets are ordinary patterns. */
object ClockPatterns {
    const val MaxLength = 64

    fun isValid(pattern: String): Boolean = pattern.length in 1..MaxLength && pattern.none { it.isISOControl() } &&
        formatter(pattern) != null

    /** A formatter for [pattern], or null when it does not parse or cannot format a zoned moment. */
    fun formatter(pattern: String, locale: java.util.Locale = java.util.Locale.getDefault()): java.time.format.DateTimeFormatter? =
        runCatching {
            java.time.format.DateTimeFormatter.ofPattern(pattern, locale).also { it.format(java.time.ZonedDateTime.now()) }
        }.getOrNull()

    /** Whether the text changes faster than once a minute: seconds, fractions or day counters (letters outside quotes). */
    fun showsSeconds(pattern: String): Boolean = pattern.replace(Regex("'[^']*'"), "").any { it in "sSnNA" }
}

/** Interval the clock gets when its text no longer shows seconds: minutes stay at most 30 s late. */
const val ClockMinuteMillis = 30_000L

/**
 * The clock's interval after its text starts or stops showing seconds: Global with seconds,
 * 30 s without. Other sensors are unchanged.
 */
fun SamplingSettings.withClockCadence(showsSeconds: Boolean): SamplingSettings = copy(
    overrides = if (showsSeconds) overrides - PanelMetric.Clock
        else overrides + (PanelMetric.Clock to RefreshRate.Custom(ClockMinuteMillis)),
)

interface SamplingStore {
    val settings: Flow<SamplingSettings>
    suspend fun save(settings: SamplingSettings)
}
