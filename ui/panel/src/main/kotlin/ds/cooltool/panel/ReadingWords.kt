package ds.cooltool.panel

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.CpuMethod
import ds.cooltool.metrics.DefaultCustomTitle
import ds.cooltool.metrics.DiskMethod
import ds.cooltool.metrics.MeasurementMethod
import ds.cooltool.metrics.MemoryMethod
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SampleState
import ds.cooltool.metrics.SensorRegistry
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * How readings are written for people: the locale of numbers and the words around values
 * (built-in sensor names, fixed text states, failure briefs). Core keeps stable English keys;
 * only this layer turns them into the app's language.
 */
interface ReadingWords {
    val locale: Locale

    /** A built-in sensor's name; a custom sensor keeps its own title ([customTitle]). */
    fun title(metric: PanelMetric, registry: SensorRegistry): String

    /** A custom sensor's title; a generated "Custom sensor N" is shown in the app's language. */
    fun customTitle(title: String): String
    fun method(method: MeasurementMethod): String

    /** A fixed text state as reported (see [ds.cooltool.metrics.TextStates]); other text passes through. */
    fun state(text: String): String

    /** A [Brief] key; an unknown key (such as `HTTP 404`) passes through. */
    fun brief(brief: String): String

    /** A System load task count: [number] is [value] as shown, followed by the word that agrees with it. */
    fun tasks(number: String, value: Double): String

    /** The task word alone, for a template's `{units}`, which cannot agree with the value. */
    val tasksUnit: String
    val waiting: String
    val unavailable: String
    val permissionRequired: String

    /** A reading's state as a screen reader says it. */
    fun sampleState(state: SampleState): String
}

/** Core's own English keys as text: JVM tests and nothing that reaches a screen. */
open class EnglishWords(override val locale: Locale = Locale.US) : ReadingWords {
    override fun title(metric: PanelMetric, registry: SensorRegistry) = registry[metric].title
    override fun customTitle(title: String) = title
    override fun method(method: MeasurementMethod) = method.title
    override fun state(text: String) = text
    override fun brief(brief: String) = brief
    override fun tasks(number: String, value: Double) = "$number tasks"
    override val tasksUnit = "tasks"
    override val waiting = "waiting for data"
    override val unavailable = "unavailable"
    override val permissionRequired = "permission required"
    override fun sampleState(state: SampleState) = state.name
}

class ResourceWords(private val resources: Resources) : ReadingWords {
    override val locale: Locale = resources.configuration.locales[0]

    override fun title(metric: PanelMetric, registry: SensorRegistry) =
        sensorTitleRes(metric)?.let(resources::getString) ?: customTitle(registry[metric].title)

    override fun customTitle(title: String) =
        DefaultCustomTitle.number(title)?.let { resources.getString(R.string.custom_sensor_untitled, it) } ?: title

    override fun method(method: MeasurementMethod) = methodRes(method)?.let(resources::getString) ?: method.title

    override fun state(text: String) = stateRes(text)?.let(resources::getString) ?: text

    override fun brief(brief: String) = briefRes(brief)?.let(resources::getString) ?: brief

    override fun tasks(number: String, value: Double): String {
        // Agreement follows the number as shown (two decimals): 1.004 reads as one task.
        val shown = (value * 100).roundToLong()
        return if (shown % 100 == 0L && abs(shown / 100) <= Int.MAX_VALUE)
            resources.getQuantityString(R.plurals.reading_tasks, (shown / 100).toInt(), number)
        else resources.getString(R.string.reading_tasks_fraction, number)
    }

    override val tasksUnit: String = resources.getString(R.string.reading_tasks_unit)

    override val waiting: String = resources.getString(R.string.reading_waiting)
    override val unavailable: String = resources.getString(R.string.reading_unavailable)
    override val permissionRequired: String = resources.getString(R.string.reading_permission_required)

    override fun sampleState(state: SampleState): String = resources.getString(when (state) {
        SampleState.Waiting -> R.string.sample_waiting
        SampleState.Ready -> R.string.sample_ready
        SampleState.Unavailable -> R.string.sample_unavailable
        SampleState.PermissionRequired -> R.string.sample_permission_required
        SampleState.Stale -> R.string.sample_stale
    })
}

/** The app's reading words, refreshed when the configuration (and so the language) changes. */
@Composable
fun readingWords(): ReadingWords {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) { ResourceWords(resources) }
}

@StringRes
fun sensorTitleRes(metric: PanelMetric): Int? = when (metric) {
    PanelMetric.CpuSystem -> R.string.sensor_cpu_system
    PanelMetric.MemoryAvailable -> R.string.sensor_memory
    PanelMetric.MemoryTotal -> R.string.sensor_memory_total
    PanelMetric.BatteryLevel -> R.string.sensor_battery
    PanelMetric.BatteryCurrent -> R.string.sensor_battery_current
    PanelMetric.BatteryVoltage -> R.string.sensor_battery_voltage
    PanelMetric.BatteryTemperature -> R.string.sensor_battery_temperature
    PanelMetric.BatteryPlugged -> R.string.sensor_battery_plugged
    PanelMetric.BatteryStatus -> R.string.sensor_battery_status
    PanelMetric.WifiSignal -> R.string.sensor_wifi_signal
    PanelMetric.CellSignal -> R.string.sensor_cell_signal
    PanelMetric.NetworkRx -> R.string.sensor_network_rx
    PanelMetric.NetworkTx -> R.string.sensor_network_tx
    PanelMetric.DataUsage -> R.string.sensor_data_usage
    PanelMetric.NetworkTransport -> R.string.sensor_network_transport
    PanelMetric.StorageAvailable -> R.string.sensor_storage_available
    PanelMetric.StorageTotal -> R.string.sensor_storage_total
    PanelMetric.Clock -> R.string.sensor_clock
    PanelMetric.CpuTemperature -> R.string.sensor_cpu_temperature
    PanelMetric.GpuTemperature -> R.string.sensor_gpu_temperature
    PanelMetric.SkinTemperature -> R.string.sensor_skin_temperature
    PanelMetric.AmbientTemperature -> R.string.sensor_ambient_temperature
    PanelMetric.DiskRead -> R.string.sensor_disk_read
    PanelMetric.DiskWrite -> R.string.sensor_disk_write
    PanelMetric.CpuFrequency -> R.string.sensor_cpu_frequency
    PanelMetric.CpuHeadroom -> R.string.sensor_cpu_headroom
    PanelMetric.GnssSatellites -> R.string.sensor_gnss_satellites
    PanelMetric.CpuProcess -> R.string.sensor_cpu_process
    PanelMetric.Notifications -> R.string.sensor_notifications
    PanelMetric.Audio -> R.string.sensor_audio
    else -> null
}

@StringRes
fun methodRes(method: MeasurementMethod): Int? = when (method) {
    CpuMethod.KernelTime -> R.string.cpu_method_kernel_time
    CpuMethod.IdleEstimate -> R.string.cpu_method_idle_estimate
    CpuMethod.SchedulerEstimate -> R.string.cpu_method_scheduler_estimate
    CpuMethod.LoadAverage -> R.string.cpu_method_load_average
    MemoryMethod.Android -> R.string.memory_method_android
    MemoryMethod.FreeCached -> R.string.memory_method_free_cached
    DiskMethod.PagingCounters -> R.string.disk_method_paging_counters
    DiskMethod.DiskStatistics -> R.string.disk_method_disk_statistics
    else -> null
}

/** Only words are translated; names such as AC, USB, Wi-Fi, VPN and Bluetooth stay as reported. */
@StringRes
fun stateRes(state: String): Int? = when (state) {
    "Charging" -> R.string.state_charging
    "Discharging" -> R.string.state_discharging
    "Full" -> R.string.state_full
    "Not charging" -> R.string.state_not_charging
    "Unplugged" -> R.string.state_unplugged
    "AC" -> R.string.state_ac
    "Wireless" -> R.string.state_wireless
    "Dock" -> R.string.state_dock
    "Cellular" -> R.string.state_cellular
    "Other transport" -> R.string.state_other_transport
    "No default network" -> R.string.state_no_default_network
    else -> null
}

@StringRes
fun briefRes(brief: String): Int? = when (brief) {
    Brief.Timeout -> R.string.brief_timeout
    Brief.NoNetwork -> R.string.brief_no_network
    Brief.HostNotFound -> R.string.brief_host_not_found
    Brief.CantConnect -> R.string.brief_cant_connect
    Brief.SecureFailed -> R.string.brief_secure_failed
    Brief.IoError -> R.string.brief_io_error
    Brief.Permission -> R.string.brief_permission
    Brief.NoMatch -> R.string.brief_no_match
    Brief.BadNumber -> R.string.brief_bad_number
    Brief.BadText -> R.string.brief_bad_text
    Brief.BadData -> R.string.brief_bad_data
    Brief.TooLarge -> R.string.brief_too_large
    Brief.NeedsShellLink -> R.string.brief_needs_shell_link
    Brief.Unbound -> R.string.brief_unbound
    Brief.Unsupported -> R.string.brief_unsupported
    Brief.Invalid -> R.string.brief_invalid
    Brief.NoSensor -> R.string.brief_no_sensor
    Brief.NoSignal -> R.string.brief_no_signal
    Brief.NotReported -> R.string.brief_not_reported
    Brief.NoData -> R.string.brief_no_data
    Brief.Unreliable -> R.string.brief_unreliable
    Brief.Rejected -> R.string.brief_rejected
    Brief.Off -> R.string.brief_off
    Brief.Offline -> R.string.brief_offline
    Brief.NoSim -> R.string.brief_no_sim
    Brief.Disabled -> R.string.brief_disabled
    Brief.Unmounted -> R.string.brief_unmounted
    Brief.Failed -> R.string.brief_failed
    Brief.Cancelled -> R.string.brief_cancelled
    Brief.RedirectLoop -> R.string.brief_redirect_loop
    Brief.NotSetUp -> R.string.brief_not_set_up
    else -> null
}
