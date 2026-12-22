package ds.cooltool.metrics

import ds.cooltool.access.Access
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class MetricUnit(val symbol: String) {
    Percent("%"), Celsius("°C"), Volts("V"), Milliamps("mA"), MiB("MiB"), KiBPerSecond("KiB/s"), MHz("MHz"),
    Dbm("dBm"), Bars("/4"), Clock(""), Satellites(""), Text(""), Tasks(" tasks"), Scalar(""),
    /** A byte count (a total, not a rate); text picks B, KiB, MiB or GiB by size, see [byteParts]. */
    Bytes("B"),
    /** Digital level relative to full scale. */
    Dbfs("dBFS"),
}

data class MetricDescriptor(
    val metric: PanelMetric,
    val title: String,
    val shortLabel: String,
    val unit: MetricUnit,
    val method: String,
    val scope: String,
    val recommendedMillis: Long = 2_000,
    val minimumMillis: Long = 250,
    val eventDriven: Boolean = false,
    /** False for internal capacity sources (total RAM/storage): sampled, never offered as a sensor. */
    val listed: Boolean = true,
    /** A text sensor whose readings carry a positive/negative state for two-color mode. */
    val twoState: Boolean = false,
    /** Read over the network: its Global is [SamplingSettings.networkMillis], not the general interval. */
    val network: Boolean = false,
    /**
     * Every reading starts a system program through Shell Link. Such sensors share the one
     * [SamplingSettings.processMillis] interval; file reads through Shell Link are not members.
     */
    val runsPrograms: Boolean = false,
    /** The longest interval this sensor can use. */
    val maximumMillis: Long = if (network) MaxNetworkIntervalMillis else MaxIntervalMillis,
)

/** Stable IDs are stored, never ordinal indices. No Android or renderer dependencies. */
object MetricCatalog {
    val descriptors = listOf(
        MetricDescriptor(PanelMetric.CpuSystem, "CPU usage", "C", MetricUnit.Percent, "Selected CPU method", "Method-specific CPU activity, presented on 0–100%; normalized proxies are not elapsed busy time", 1_000),
        MetricDescriptor(PanelMetric.MemoryAvailable, "RAM usage", "R", MetricUnit.MiB, "Selected RAM method", "Used or available RAM by the selected method"),
        MetricDescriptor(PanelMetric.MemoryTotal, "Total RAM", "RT", MetricUnit.MiB, "Selected RAM method", "System total from the same source as available/used", listed = false),
        MetricDescriptor(PanelMetric.BatteryLevel, "Battery", "B", MetricUnit.Percent, "android.battery.broadcast", "Battery", eventDriven = true),
        MetricDescriptor(PanelMetric.BatteryCurrent, "Battery current", "BC", MetricUnit.Milliamps, "Android BatteryManager.CURRENT_NOW", "Net battery current, not charger input; OEM units/sign not independently calibrated", 5_000, 1_000),
        MetricDescriptor(PanelMetric.BatteryVoltage, "Battery voltage", "BV", MetricUnit.Volts, "android.battery.broadcast", "Battery", eventDriven = true),
        MetricDescriptor(PanelMetric.BatteryTemperature, "Battery temperature", "BT", MetricUnit.Celsius, "android.battery.broadcast", "Battery, not ambient", eventDriven = true),
        MetricDescriptor(PanelMetric.BatteryPlugged, "Battery power source", "BP", MetricUnit.Text, "android.battery.broadcast", "Plugged connection; does not prove charging", eventDriven = true),
        MetricDescriptor(PanelMetric.BatteryStatus, "Charging status", "BS", MetricUnit.Text, "android.battery.broadcast", "Battery status, not plugged state", eventDriven = true, twoState = true),
        MetricDescriptor(PanelMetric.WifiSignal, "Wi-Fi signal", "W", MetricUnit.Dbm, "android.wifi.signal", "Connected Wi-Fi radio; not default VPN", eventDriven = true),
        MetricDescriptor(PanelMetric.CellSignal, "Mobile signal", "S", MetricUnit.Bars, "android.telephony.signal", "Default subscription Android bars, not calibrated dBm", eventDriven = true),
        MetricDescriptor(PanelMetric.NetworkRx, "Download", "D", MetricUnit.KiBPerSecond, "android.trafficstats", "Device network traffic of the selected channel (all, mobile or Wi-Fi)", 1_000),
        MetricDescriptor(PanelMetric.NetworkTx, "Upload", "U", MetricUnit.KiBPerSecond, "android.trafficstats", "Device network traffic of the selected channel (all, mobile or Wi-Fi)", 1_000),
        MetricDescriptor(PanelMetric.DataUsage, "Data usage", "DU", MetricUnit.Bytes, "android.netstats.summary (Usage access)", "Bytes moved on the selected channel since the last reset", 10_000, 5_000),
        MetricDescriptor(PanelMetric.NetworkTransport, "Default network", "N", MetricUnit.Text, "android.connectivity.callback", "Default network transports, including VPN", eventDriven = true),
        MetricDescriptor(PanelMetric.StorageAvailable, "Storage usage", "DA", MetricUnit.MiB, "android.statfs", "Selected app-accessible mounted volume", 30_000, 1_000),
        MetricDescriptor(PanelMetric.StorageTotal, "Storage total", "DT", MetricUnit.MiB, "android.statfs", "Selected app-accessible mounted volume", 30_000, 1_000, listed = false),
        MetricDescriptor(PanelMetric.Clock, "Date/time", "T", MetricUnit.Clock, "java.time.clock", "System wall clock and current time zone", 1_000, 1_000),
        MetricDescriptor(PanelMetric.CpuTemperature, "CPU temperature", "CT", MetricUnit.Celsius, "android.thermal.hal (Shell Link)", "Hottest CPU sensor the thermal HAL reports", 2_000, 1_000, runsPrograms = true),
        MetricDescriptor(PanelMetric.GpuTemperature, "GPU temperature", "GT", MetricUnit.Celsius, "android.thermal.hal (Shell Link)", "Hottest GPU sensor the thermal HAL reports", 2_000, 1_000, runsPrograms = true),
        MetricDescriptor(PanelMetric.SkinTemperature, "Skin temperature", "ST", MetricUnit.Celsius, "android.thermal.hal (Shell Link)", "Device surface (skin) estimate the thermal HAL reports", 2_000, 1_000, runsPrograms = true),
        MetricDescriptor(PanelMetric.AmbientTemperature, "Ambient temperature", "ET", MetricUnit.Celsius, "android.sensor.ambient_temperature", "Dedicated ambient sensor only, never battery temperature", eventDriven = true),
        MetricDescriptor(PanelMetric.DiskRead, "Disk read", "DR", MetricUnit.KiBPerSecond, "Selected disk method (Shell Link)", "System-wide disk reads/writes", 1_000, 500),
        MetricDescriptor(PanelMetric.DiskWrite, "Disk write", "DW", MetricUnit.KiBPerSecond, "Selected disk method (Shell Link)", "System-wide disk reads/writes", 1_000, 500),
        MetricDescriptor(PanelMetric.CpuFrequency, "CPU policy frequency", "CF", MetricUnit.MHz, "linux.cpufreq", "Selected policy/cluster; reported, not measured utilization", 1_000),
        MetricDescriptor(PanelMetric.CpuHeadroom, "CPU capacity headroom", "CH", MetricUnit.Percent, "android.systemhealth.cpu_headroom", "API 36+ capacity estimate; not CPU utilization", 2_000, 1_000),
        MetricDescriptor(PanelMetric.GnssSatellites, "GNSS satellites", "G", MetricUnit.Satellites, "android.gnss.status", "Used in fix / visible; no coordinates stored", minimumMillis = 1_000, eventDriven = true),
        MetricDescriptor(PanelMetric.CpuProcess, "CoolTool CPU", "CP", MetricUnit.Percent, "android.process.cpu_time", "This app only, share of all online cores", 1_000),
        MetricDescriptor(PanelMetric.Notifications, "Notifications", "NT", MetricUnit.Scalar, "android.notification.listener (Notification access)", "Active notifications of other apps that pass the sensor's filters", eventDriven = true),
        MetricDescriptor(PanelMetric.Audio, "Audio", "A", MetricUnit.Dbfs, "Shared audio capture", "Digital level relative to full scale; no acoustic calibration", eventDriven = true),
    )
    init {
        require(descriptors.map { it.metric }.toSet() == PanelMetric.entries.toSet())
        require(descriptors.map { it.metric }.distinct().size == descriptors.size)
        require(PanelMetric.entries.map { it.storageKey }.distinct().size == PanelMetric.entries.size)
        require(descriptors.all { it.shortLabel.length in 1..2 })
        require(descriptors.map { it.shortLabel }.distinct().size == descriptors.size)
    }
    operator fun get(metric: PanelMetric) = descriptors.first { it.metric == metric }
}

enum class SampleState { Waiting, Ready, Unavailable, PermissionRequired, Stale }

/** Ready and Stale both carry a displayable value; Stale only says the fresh one is late (see `docs/architecture.md`). */
val SampleState.hasReading: Boolean get() = this == SampleState.Ready || this == SampleState.Stale

sealed interface MetricValue {
    data class Number(val value: Double) : MetricValue
    /** [positive] is the two-state flag of [MetricDescriptor.twoState] sensors, null otherwise. */
    data class Label(val text: String, val positive: Boolean? = null) : MetricValue
    data class Satellites(val used: Int, val visible: Int) : MetricValue
    /** The moment and its text in the clock's [pattern]; the text is the reading, like any other sensor's. */
    data class Clock(val epochMillis: Long, val text: String, val pattern: String = DefaultClockPattern) : MetricValue
}

data class MetricSample(
    val state: SampleState = SampleState.Waiting,
    val value: MetricValue? = null,
    val reason: String? = null,
    val sampledAtMillis: Long? = null,
    val cpuMethod: CpuMethod? = null,
    val cpuPolicy: String? = null,
    val cpuRawValue: Double? = null,
    val cpuReference: Double? = null,
    val cpuShowRaw: Boolean = false,
    val memoryMethod: MemoryMethod? = null,
    /** The measured RAM/storage total, attached by the monitor from the same source; never sampled separately. */
    val capacity: Double? = null,
    val customDefinition: CustomReadIdentity? = null,
    /** One or two words for why an Unavailable or PermissionRequired sample has no value (see [Brief]); [reason] stays the full text. */
    val brief: String? = null,
    /** The access whose absence made this a [SampleState.PermissionRequired] sample; null for any other reason. */
    val missingAccess: Access? = null,
    /** What a network sensor read: channel, direction and reset time. A change publishes at once. */
    val network: NetworkRead? = null,
    /** The filters a Notifications sample was counted with. A change publishes at once. */
    /** What a person reads about a failed custom read; [reason] keeps its English text for diagnostics. */
    val problem: Problem? = null,
    val notifications: NotificationSettings? = null,
) {
    companion object {
        fun number(value: Double, at: Long) = if (value.isFinite()) {
            MetricSample(SampleState.Ready, MetricValue.Number(value), sampledAtMillis = at)
        } else unavailable(ProblemKind.NonFiniteValue(), Brief.BadNumber)
        fun label(value: String, at: Long, positive: Boolean? = null) =
            MetricSample(SampleState.Ready, MetricValue.Label(value, positive), sampledAtMillis = at)
        /** Every unavailable sample names its [brief] where it is created; reasons are never parsed for it. */
        fun unavailable(reason: String, brief: String) = MetricSample(SampleState.Unavailable, reason = reason, brief = brief)
        fun unavailable(problem: Problem, brief: String) =
            MetricSample(SampleState.Unavailable, reason = problem.english, brief = brief, problem = problem)
        /** The reading needs [access], which is not granted: the UI offers exactly that. */
        fun missing(access: Access, reason: String, brief: String = Brief.Permission) =
            MetricSample(SampleState.PermissionRequired, reason = reason, missingAccess = access, brief = brief)
        /** A permission outside the access model (a document grant, a normal permission Android denied). */
        fun permission(reason: String, brief: String = Brief.Permission) =
            MetricSample(SampleState.PermissionRequired, reason = reason, brief = brief)
        fun permission(problem: Problem, brief: String = Brief.Permission) =
            MetricSample(SampleState.PermissionRequired, reason = problem.english, brief = brief, problem = problem)
        fun waiting(reason: String) = MetricSample(reason = reason)
        fun waiting(problem: Problem) = MetricSample(reason = problem.english, problem = problem)
    }
}

data class SourceRequest(
    val intervals: Map<PanelMetric, Long> = emptyMap(),
    val cpuPolicy: String = "policy0",
    val storageVolume: String = "internal",
    val clockPattern: String = DefaultClockPattern,
    val cpuMethod: CpuMethod = CpuMethod.KernelTime,
    val cpuShowRaw: Boolean = false,
    val memoryMethod: MemoryMethod = MemoryMethod.Android,
    val diskMethod: DiskMethod = DiskMethod.PagingCounters,
    val network: NetworkSettings = NetworkSettings(),
    val notifications: NotificationSettings = NotificationSettings(),
) {
    val intervalMillis get() = intervals.values.minOrNull() ?: 2_000
}

interface MetricSource {
    val metrics: Set<PanelMetric>
    /** One collection owns callbacks/counter baselines. Cadence edits must not reset them. */
    fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>>
}

fun interface MonotonicClock { fun millis(): Long }
