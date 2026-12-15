package ds.cooltool.metrics

import ds.cooltool.access.Access
import kotlinx.coroutines.flow.StateFlow

/**
 * The fixed requests the Shell Link helper answers. Anything else goes through [ShellCommand]: a
 * program from the fixed [ShellProgram] list with the user's own arguments, never a shell line.
 */
enum class ShellRequest(val wire: String) {
    Ping("ping"), ProcStat("stat"), DiskStats("diskstats"), VmStat("vmstat"), Thermal("thermal"), Stop("stop");

    companion object {
        fun fromWire(wire: String) = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * Programs a custom Process source may run through Shell Link (maintainer decision 2026-12-03).
 * The program comes from this fixed list; the arguments are the user's own, passed as separate
 * words straight to the program: no shell, so no pipes, redirection, quoting or a second command.
 */
enum class ShellProgram(val command: String, val title: String, val defaultArguments: String) {
    Top("top", "top", "-b -n 1 -m 5 -o NAME,%CPU -s 2 -q"),
    Ps("ps", "ps", "-A -o NAME,RSS"),
    Dumpsys("dumpsys", "dumpsys", "battery"),
    Getprop("getprop", "getprop", "ro.product.model"),
    Df("df", "df", "/data"),
    Uptime("uptime", "uptime", "");

    /** The program with its default arguments, as a stored command line. */
    fun line() = if (defaultArguments.isEmpty()) command else "$command $defaultArguments"

    companion object {
        fun of(command: String) = entries.firstOrNull { it.command == command }
    }
}

/** One run of a [ShellProgram]; [line] is the program followed by its arguments, separated by spaces. */
data class ShellCommand(val program: ShellProgram, val arguments: List<String> = emptyList()) {
    init {
        require(arguments.size <= MaxArguments) { "At most $MaxArguments arguments" }
        require(arguments.all { word -> word.isNotEmpty() && word.none { it.isWhitespace() || it.isISOControl() } })
        require(line.length <= MaxLength) { "At most $MaxLength characters" }
    }

    val line: String get() = (listOf(program.command) + arguments).joinToString(" ")

    companion object {
        const val MaxLength = 512
        const val MaxArguments = 32

        /** The command for a stored [line], or null when it does not start with a listed program. */
        fun parse(line: String): ShellCommand? {
            val words = line.trim().split(' ', '\t').filter { it.isNotEmpty() }
            val program = words.firstOrNull()?.let(ShellProgram::of) ?: return null
            return runCatching { ShellCommand(program, words.drop(1)) }.getOrNull()
        }

        fun of(program: ShellProgram, arguments: String): ShellCommand? = parse(program.command + " " + arguments)
    }
}

sealed interface ShellResult {
    data class Text(val text: String) : ShellResult
    /** Shell Link is not set up or not running: the sensor shows Needs Shell Link, never a zero. */
    data object NotRunning : ShellResult
    data class Failed(val problem: Problem, val brief: String = Brief.IoError) : ShellResult
}

/** App-side access to the Shell Link helper (see docs/shell-link.md). */
interface ShellReader {
    val running: StateFlow<Boolean>
    suspend fun read(request: ShellRequest): ShellResult
    /** Runs [command] as the shell user and returns its combined output, at most 64 KiB. */
    suspend fun run(command: ShellCommand): ShellResult
}

/** The sample of a source that needs Shell Link while it is off; the UI offers to set it up. */
fun shellLinkRequired() = MetricSample.missing(Access.ShellLink, "Needs Shell Link", Brief.NeedsShellLink)

/** Android thermal HAL sensor types (android.os.Temperature.TYPE_*). */
object ThermalType {
    const val Cpu = 0
    const val Gpu = 1
    const val Skin = 3
}

/**
 * The hottest reading per HAL type from `dumpsys thermalservice` "Current temperatures from HAL".
 * NaN and implausible values are dropped, never reported as zero.
 */
fun decodeThermalHal(text: String): Map<Int, Double> {
    val section = text.substringAfter("Current temperatures from HAL:", "").lineSequence().drop(1)
        .takeWhile { it.startsWith("\t") || it.startsWith(" ") }
    val pattern = Regex("""Temperature\{mValue=([^,]+), mType=(-?\d+),""")
    val result = mutableMapOf<Int, Double>()
    section.forEach { line ->
        val match = pattern.find(line) ?: return@forEach
        val value = match.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() && it in -60.0..200.0 } ?: return@forEach
        val type = match.groupValues[2].toInt()
        result[type] = maxOf(result[type] ?: value, value)
    }
    return result
}

fun thermalSample(temperatures: Map<Int, Double>, type: Int, at: Long): MetricSample =
    temperatures[type]?.let { MetricSample.number(it, at) }
        ?: MetricSample.unavailable("The thermal HAL reports no sensor of this type on this device", Brief.NoSensor)

/** Bytes read and written by whole physical disks (512-byte sectors, per the kernel ABI). */
data class DiskTotals(val readBytes: Long, val writtenBytes: Long)

private val physicalDisk = Regex("""(sd[a-z]+|vd[a-z]+|mmcblk\d+|nvme\d+n\d+|hd[a-z]+|xvd[a-z]+)""")

/** Partitions, device-mapper, loop, zram and ram devices are excluded so layered I/O is counted once. */
fun decodeDiskStats(text: String): DiskTotals? {
    var read = 0L
    var written = 0L
    var disks = 0
    text.lineSequence().forEach { line ->
        val fields = line.trim().split(Regex("\\s+"))
        if (fields.size < 10 || !physicalDisk.matches(fields[2])) return@forEach
        val sectorsRead = fields[5].toLongOrNull() ?: return null
        val sectorsWritten = fields[9].toLongOrNull() ?: return null
        if (sectorsRead < 0 || sectorsWritten < 0) return null
        read += sectorsRead * 512
        written += sectorsWritten * 512
        disks++
    }
    return if (disks == 0) null else DiskTotals(read, written)
}

/** Disk read/write source; both need Shell Link and neither falls back to the other. */
enum class DiskMethod(override val id: String, override val title: String, override val scope: String) : MeasurementMethod {
    PagingCounters("vmstat", "Paging counters",
        "Kernel /proc/vmstat pgpgin/pgpgout: data read from and written to all block devices, including swap"),
    DiskStatistics("diskstats", "Disk statistics",
        "Kernel /proc/diskstats: sectors read and written by whole physical disks"),
}

val diskMetrics = setOf(PanelMetric.DiskRead, PanelMetric.DiskWrite)

/** KiB paged in (read) and out (written) since boot from /proc/vmstat, as bytes; null when absent. */
fun decodeVmStat(text: String): DiskTotals? {
    val values = text.lineSequence().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size == 2 && (parts[0] == "pgpgin" || parts[0] == "pgpgout")) parts[0] to parts[1].toLongOrNull() else null
    }.toMap()
    val read = values["pgpgin"]?.takeIf { it >= 0 } ?: return null
    val written = values["pgpgout"]?.takeIf { it >= 0 } ?: return null
    return DiskTotals(read * 1024, written * 1024)
}
