package ds.cooltool.metrics

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Text units a sensor can be shown in besides its native unit (absent = native).
 * Percent is of the sensor's gauge range: 0 to the measured total for RAM/storage, otherwise
 * the display range (minimum → 0%, maximum → 100%).
 */
enum class DisplayUnit(val key: String, val label: String) {
    MiB("mib", "MiB"), GiB("gib", "GiB"), MiBPerSecond("mibps", "MiB/s"), Percent("percent", "%"),
    /** Audio level in decibels relative to digital full scale (100% = 0 dBFS). */
    Dbfs("dbfs", "dBFS");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/** The native-unit choice first (null), then the alternatives; empty when the sensor has no choice. */
fun displayUnitOptions(metric: PanelMetric, registry: SensorRegistry = SensorRegistry.BuiltIn): List<DisplayUnit?> = when {
    // A custom number: its own unit or the position between its gauge minimum and maximum.
    metric.isCustom -> if (metric in registry && registry[metric].unit != MetricUnit.Text) listOf(null, DisplayUnit.Percent)
        else emptyList()
    else -> builtInUnitOptions(metric)
}

private fun builtInUnitOptions(metric: PanelMetric): List<DisplayUnit?> = when (metric) {
    PanelMetric.MemoryAvailable, PanelMetric.StorageAvailable ->
        listOf(null, DisplayUnit.GiB, DisplayUnit.Percent)
    PanelMetric.NetworkRx, PanelMetric.NetworkTx,
    PanelMetric.DiskRead, PanelMetric.DiskWrite -> listOf(null, DisplayUnit.MiBPerSecond)
    // Auto-scaled bytes, a fixed MiB or GiB, or the share of the plan limit set as the sensor's range.
    PanelMetric.DataUsage -> listOf(null, DisplayUnit.MiB, DisplayUnit.GiB, DisplayUnit.Percent)
    PanelMetric.BatteryTemperature, PanelMetric.AmbientTemperature, PanelMetric.CpuTemperature,
    PanelMetric.GpuTemperature, PanelMetric.SkinTemperature, PanelMetric.WifiSignal, PanelMetric.CellSignal,
    PanelMetric.BatteryVoltage, PanelMetric.CpuFrequency -> listOf(null, DisplayUnit.Percent)
    PanelMetric.Audio -> listOf(null, DisplayUnit.Dbfs)
    else -> emptyList()
}

/** The measured total that Percent text divides by. */
fun capacityMetric(metric: PanelMetric): PanelMetric? = when (metric) {
    PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> PanelMetric.MemoryTotal
    PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> PanelMetric.StorageTotal
    else -> null
}

/**
 * How a sensor's gauge/chart bounds are chosen. Bounds the app knows exactly (percentages,
 * measured capacity, signal bars) are not [adjustable]. Otherwise the user picks the scale; with
 * [auto] both wheels start at an Auto detent (a well-known default or a measured reference).
 * A [fixedMinimum] is implicit and gets no wheel. Stops are the wheels' detents, in native units.
 */
data class ScalePolicy(
    val auto: Boolean,
    val suggested: PlotRange,
    val maximumStops: List<Double> = emptyList(),
    val fixedMinimum: Double? = 0.0,
    val minimumStops: List<Double> = emptyList(),
    val logarithmic: Boolean = false,
    val adjustable: Boolean = true,
    /** The gauge fills by the logarithm of the value (decibels), so quiet and loud both read. */
    val logarithmicGauge: Boolean = false,
) {
    init {
        require(!adjustable || maximumStops.size >= 2 && (fixedMinimum != null || minimumStops.size >= 2))
        require(fixedMinimum == null || !adjustable || fixedMinimum < maximumStops.first())
    }

    fun withMaximum(current: PlotRange, maximum: Double): PlotRange? {
        val minimum = fixedMinimum ?: current.minimum
        return if (minimum < maximum) PlotRange(minimum, maximum) else null
    }

    fun withMinimum(current: PlotRange, minimum: Double): PlotRange? =
        if (fixedMinimum == null && minimum < current.maximum) PlotRange(minimum, current.maximum) else null
}

/** Lithium-ion cell envelope: 3.0 V discharge cutoff to 4.45 V high-voltage charge limit. */
val LithiumIonVoltage = PlotRange(3.0, 4.45)

/** Typical usable Wi-Fi RSSI: −100 dBm (no link) to −30 dBm (next to the router). */
val WifiRssiRange = PlotRange(-100.0, -30.0)

/** 1–1.5–2–3–5–7.5 per decade, so a log-scaled slider has even, readable detents. */
fun logStops(from: Double, to: Double): List<Double> {
    val result = mutableListOf<Double>()
    var decade = 10.0.pow(kotlin.math.floor(kotlin.math.log10(from)))
    while (decade <= to) {
        listOf(1.0, 1.5, 2.0, 3.0, 5.0, 7.5).map { it * decade }.filter { it in from..to }.forEach(result::add)
        decade *= 10
    }
    return result
}

/**
 * Log detents that read as round numbers in the unit they are shown in: below [switchAt] base
 * units they are round base values (1 000 KiB/s); from there on they are round multiples of the
 * next unit ([factor] base units: 10, 15, 20 … MiB/s).
 */
fun unitLogStops(from: Double, to: Double, factor: Double = 1024.0, switchAt: Double = 10_000.0): List<Double> =
    logStops(from, minOf(to, switchAt - 1)) +
        logStops(10.0, to / factor).map { it * factor }.filter { it >= switchAt && it <= to }

/** Powers of two and their 1.5× midpoints (512 MiB, 768 MiB, 1 GiB, 1.5 GiB, …): sizes read as whole units. */
fun binaryStops(from: Double, to: Double): List<Double> {
    val result = mutableListOf<Double>()
    var power = 1.0
    while (power <= to) {
        listOf(power, power * 1.5).filter { it in from..to }.forEach(result::add)
        power *= 2
    }
    return result
}

fun linearStops(from: Double, to: Double, step: Double): List<Double> {
    val count = ((to - from) / step).roundToLong().toInt()
    return (0..count).map { from + it * step }.map { if (abs(it) < step / 1e6) 0.0 else (it / step).roundToLong() * step }
}

private const val MiB = 1024.0 * 1024
private const val GiB = 1024.0 * MiB

/** Data plan sizes, the range of Data usage (bytes): 100 MiB up to 2 TiB. */
val DataUsageStops: List<Double> = listOf(100.0, 250.0, 500.0).map { it * MiB } +
    listOf(1.0, 2.0, 3.0, 5.0, 8.0, 10.0, 15.0, 20.0, 30.0, 50.0, 75.0, 100.0, 150.0, 200.0, 300.0, 500.0,
        750.0, 1000.0, 2000.0).map { it * GiB }

private fun fixed(range: PlotRange) = ScalePolicy(true, range, adjustable = false)

/** Null: the sensor has no scale (text, clock, custom sensors). */
/** 100 mA steps up to 5 A, then 500 mA steps up to 30 A. */
private val BatteryCurrentStops = linearStops(100.0, 5_000.0, 100.0) + linearStops(5_500.0, 30_000.0, 500.0)

fun scalePolicy(metric: PanelMetric): ScalePolicy? = when (metric) {
    PanelMetric.BatteryLevel, PanelMetric.CpuHeadroom, PanelMetric.CpuProcess, PanelMetric.CpuSystem ->
        fixed(PlotRange(0.0, 100.0))
    PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> fixed(PlotRange(0.0, 8192.0))
    PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> fixed(PlotRange(0.0, 131_072.0))
    PanelMetric.CellSignal -> fixed(PlotRange(0.0, 4.0))
    PanelMetric.BatteryVoltage -> ScalePolicy(true, LithiumIonVoltage, linearStops(2.5, 5.0, 0.05),
        fixedMinimum = null, minimumStops = linearStops(0.0, 4.5, 0.05))
    PanelMetric.CpuFrequency -> ScalePolicy(true, PlotRange(0.0, 5000.0), linearStops(500.0, 6000.0, 100.0))
    PanelMetric.NetworkRx, PanelMetric.NetworkTx ->
        ScalePolicy(false, PlotRange(0.0, 1000.0), unitLogStops(1.0, 1_024_000.0), logarithmic = true)
    PanelMetric.DataUsage -> ScalePolicy(false, PlotRange(0.0, 5.0 * GiB), DataUsageStops)
    PanelMetric.DiskRead, PanelMetric.DiskWrite ->
        ScalePolicy(false, PlotRange(0.0, 102_400.0), unitLogStops(10.0, 7_680_000.0), logarithmic = true)
    PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature ->
        ScalePolicy(false, PlotRange(20.0, 100.0), linearStops(30.0, 150.0, 1.0),
            fixedMinimum = null, minimumStops = linearStops(-20.0, 60.0, 1.0))
    PanelMetric.WifiSignal -> ScalePolicy(true, WifiRssiRange, linearStops(-90.0, 0.0, 1.0),
        fixedMinimum = null, minimumStops = linearStops(-120.0, -40.0, 1.0))
    PanelMetric.BatteryTemperature, PanelMetric.AmbientTemperature ->
        ScalePolicy(false, PlotRange(-20.0, 80.0), linearStops(0.0, 150.0, 1.0),
            fixedMinimum = null, minimumStops = linearStops(-40.0, 60.0, 1.0))
    // Fast chargers (100–240 W into dual-cell packs) push well over 10 A into the battery.
    PanelMetric.BatteryCurrent -> ScalePolicy(false, PlotRange(-2000.0, 2000.0), BatteryCurrentStops,
        fixedMinimum = null, minimumStops = BatteryCurrentStops.map { -it }.reversed().plus(0.0))
    PanelMetric.GnssSatellites -> ScalePolicy(false, PlotRange(0.0, 10.0), linearStops(4.0, 64.0, 1.0))
    PanelMetric.Notifications -> ScalePolicy(false, PlotRange(0.0, 10.0), linearStops(1.0, 100.0, 1.0))
    // Stored in percent of full scale; detents are whole decibels. The output mix may exceed 0 dBFS.
    PanelMetric.Audio -> ScalePolicy(false, AudioLevelRange, AudioMaximumStops, fixedMinimum = null,
        minimumStops = AudioMinimumStops, logarithmic = true, logarithmicGauge = true)
    else -> null
}

/** Percent of digital full scale at [decibels] dBFS. */
fun dbfsPercent(decibels: Double): Double = 100.0 * 10.0.pow(decibels / 20)

/** dBFS of a level in percent of full scale; minus infinity for silence. */
fun percentDbfs(percent: Double): Double =
    if (percent <= 0) Double.NEGATIVE_INFINITY else 20 * kotlin.math.log10(percent / 100)

private fun dbfsStops(from: Int, to: Int): List<Double> = (from..to).map { dbfsPercent(it.toDouble()) }
private val AudioMinimumStops = dbfsStops(-90, -20)
private val AudioMaximumStops = dbfsStops(-40, 6)

/** −60 to 0 dBFS: a quiet room to digital clipping. */
val AudioLevelRange = PlotRange(dbfsPercent(-60.0), dbfsPercent(0.0))

/**
 * Detents of the Alert at wheel inside [range]: the sensor's own scale detents where it has
 * enough of them, else about a hundred round steps (1, 2 or 5 × 10ⁿ; whole bars).
 */
fun alertStops(metric: PanelMetric, range: PlotRange, unit: MetricUnit): List<Double> {
    val policy = scalePolicy(metric)
    val own = policy?.let { it.minimumStops + it.maximumStops + listOfNotNull(it.fixedMinimum) }.orEmpty()
        .filter { it in range.minimum..range.maximum }.distinct().sorted()
    if (own.size >= 10) return own
    val span = range.maximum - range.minimum
    val step = if (unit == MetricUnit.Bars) 1.0 else {
        val rough = span / 100
        val decade = 10.0.pow(kotlin.math.floor(kotlin.math.log10(rough)))
        listOf(1.0, 2.0, 5.0, 10.0).map { it * decade }.first { it >= rough }
    }
    val first = kotlin.math.ceil(range.minimum / step) * step
    val last = kotlin.math.floor(range.maximum / step) * step
    return if (last <= first) listOf(range.minimum, range.maximum).distinct() else linearStops(first, last, step)
}
