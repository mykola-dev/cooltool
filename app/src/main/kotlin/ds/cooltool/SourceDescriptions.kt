package ds.cooltool

import android.content.res.Resources
import ds.cooltool.metrics.*
import ds.cooltool.panel.formatCpuRaw
import ds.cooltool.panel.ReadingWords

/**
 * Source details in plain language: what the sensor reads and how. Generic lines (interval, last
 * sample, scope) stay out; a cadence note appears only where updates behave differently.
 */
internal fun sourceDescription(
    metric: PanelMetric, reading: MetricSample, draft: SamplingSettings, registry: SensorRegistry, words: ReadingWords,
    resources: Resources,
): List<String> = buildList {
    fun add(id: Int) = add(resources.getString(id))
    val read = metric == PanelMetric.DiskRead || metric == PanelMetric.NetworkRx
    when (metric) {
        PanelMetric.CpuSystem -> {
            add(when (draft.cpuMethod) {
                CpuMethod.KernelTime -> R.string.src_cpu_kernel
                CpuMethod.IdleEstimate -> R.string.src_cpu_idle
                CpuMethod.SchedulerEstimate -> R.string.src_cpu_scheduler
                CpuMethod.LoadAverage -> R.string.src_cpu_load
            })
            formatCpuRaw(reading, words)?.let { add(resources.getString(R.string.src_raw_now, it)) }
        }
        PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> add(when (draft.memoryMethod) {
            MemoryMethod.Android -> R.string.src_memory_android
            MemoryMethod.FreeCached -> R.string.src_memory_free_cached
        })
        PanelMetric.BatteryLevel -> add(R.string.src_battery_level)
        PanelMetric.BatteryStatus -> add(R.string.src_battery_status)
        PanelMetric.BatteryCurrent -> add(R.string.src_battery_current)
        PanelMetric.BatteryVoltage -> add(R.string.src_battery_voltage)
        PanelMetric.BatteryTemperature -> add(R.string.src_battery_temperature)
        PanelMetric.BatteryPlugged -> add(R.string.src_battery_plugged)
        PanelMetric.WifiSignal -> add(R.string.src_wifi_signal)
        PanelMetric.CellSignal -> add(R.string.src_cell_signal)
        PanelMetric.NetworkRx, PanelMetric.NetworkTx -> {
            add(when (draft.network.channel(metric)) {
                NetworkChannel.All -> if (read) R.string.src_rx_all else R.string.src_tx_all
                NetworkChannel.Mobile -> if (read) R.string.src_rx_mobile else R.string.src_tx_mobile
                NetworkChannel.WiFi -> if (read) R.string.src_rx_wifi else R.string.src_tx_wifi
            })
            if (draft.network.channel(metric) == NetworkChannel.WiFi) add(R.string.src_wifi_difference)
        }
        PanelMetric.DataUsage -> {
            add(R.string.src_data_usage)
            add(R.string.src_data_usage_delay)
        }
        PanelMetric.NetworkTransport -> add(R.string.src_network_transport)
        PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> add(R.string.src_storage)
        PanelMetric.Clock -> add(R.string.src_clock)
        PanelMetric.CpuTemperature -> add(R.string.src_cpu_temperature)
        PanelMetric.GpuTemperature -> add(R.string.src_gpu_temperature)
        PanelMetric.SkinTemperature -> add(R.string.src_skin_temperature)
        PanelMetric.AmbientTemperature -> add(R.string.src_ambient_temperature)
        PanelMetric.DiskRead, PanelMetric.DiskWrite -> add(when (draft.diskMethod) {
            DiskMethod.DiskStatistics -> if (read) R.string.src_disk_read_stats else R.string.src_disk_write_stats
            DiskMethod.PagingCounters -> if (read) R.string.src_disk_read_paging else R.string.src_disk_write_paging
        })
        PanelMetric.CpuFrequency -> add(R.string.src_cpu_frequency)
        PanelMetric.CpuHeadroom -> add(R.string.src_cpu_headroom)
        PanelMetric.GnssSatellites -> {
            add(R.string.src_gnss)
            add(R.string.src_gnss_updates)
        }
        PanelMetric.CpuProcess -> add(R.string.src_cpu_process)
        PanelMetric.Notifications -> {
            add(resources.getString(when (draft.notifications.count) {
                NotificationCount.Notifications -> R.string.src_notifications_count
                NotificationCount.Apps -> R.string.src_notifications_apps
            }) + " " + resources.getString(R.string.src_notifications_rules))
            add(R.string.src_notifications_privacy)
        }
        // A ready-made sensor says what it reads; other custom sensors use their descriptor (their editor explains the recipe).
        else -> registry.unchangedPreset(metric)?.let(::presetDescription)?.let { add(it) }
            ?: registry[metric].let { add("${it.method}. ${it.scope}") }
    }
    sourceApi(metric, draft, registry, resources)?.let { add(resources.getString(R.string.src_api, it)) }
}

/** The preset a custom sensor was made from, while its source and recipe are still the preset's own. */
private fun SensorRegistry.unchangedPreset(metric: PanelMetric): CustomPreset? {
    val sensor = customSensor(metric) ?: return null
    return CustomPresets.of(sensor.preset)?.takeIf {
        sensor.recipe?.normalized() == it.recipe.normalized() && sensor.binding?.location == it.location
    }
}

private fun presetDescription(preset: CustomPreset): Int? = when (preset) {
    CustomPresets.TopProcess -> R.string.src_preset_top_process
    CustomPresets.BatteryCycles -> R.string.src_preset_battery_cycles
    CustomPresets.BatteryCharge -> R.string.src_preset_battery_charge
    CustomPresets.ForegroundApp -> R.string.src_preset_foreground_app
    CustomPresets.LoadAverage -> R.string.src_preset_load_average
    CustomPresets.DisplayRefreshRate -> R.string.src_preset_refresh_rate
    CustomPresets.KyivTemperature -> R.string.src_preset_kyiv_temperature
    CustomPresets.BitcoinUsd -> R.string.src_preset_bitcoin
    CustomPresets.ThermalZone -> R.string.src_preset_thermal_zone
    CustomPresets.SwapFree -> R.string.src_preset_swap_free
    else -> null
}

/** The Android API, file or command the reading comes from, for readers who want the technical name. */
private fun sourceApi(metric: PanelMetric, draft: SamplingSettings, registry: SensorRegistry, resources: Resources): String? {
    fun shell(api: String) = resources.getString(R.string.src_via_shell_link, api)
    registry.unchangedPreset(metric)?.let { preset ->
        val location = preset.location ?: return null
        return if (preset.recipe.sourceKind == CustomSourceKind.Process) shell(location) else location
    }
    return when (metric) {
        PanelMetric.CpuSystem -> when (draft.cpuMethod) {
            CpuMethod.KernelTime -> shell("/proc/stat")
            CpuMethod.IdleEstimate -> "/sys/devices/system/cpu/cpu*/cpuidle/state*/time"
            CpuMethod.SchedulerEstimate -> "/sys/devices/system/cpu/cpu0/core_ctl/global_state"
            CpuMethod.LoadAverage -> resources.getString(R.string.src_api_load_average)
        }
        PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> when (draft.memoryMethod) {
            MemoryMethod.Android -> "ActivityManager.getMemoryInfo() → MemoryInfo.availMem, totalMem"
            MemoryMethod.FreeCached -> "/proc/meminfo: MemFree + Cached, MemTotal"
        }
        PanelMetric.BatteryLevel -> "Intent.ACTION_BATTERY_CHANGED: BatteryManager.EXTRA_LEVEL / EXTRA_SCALE"
        PanelMetric.BatteryStatus -> "Intent.ACTION_BATTERY_CHANGED: BatteryManager.EXTRA_STATUS"
        PanelMetric.BatteryCurrent -> "BatteryManager.getIntProperty(BATTERY_PROPERTY_CURRENT_NOW)"
        PanelMetric.BatteryVoltage -> "Intent.ACTION_BATTERY_CHANGED: BatteryManager.EXTRA_VOLTAGE"
        PanelMetric.BatteryTemperature -> "Intent.ACTION_BATTERY_CHANGED: BatteryManager.EXTRA_TEMPERATURE"
        PanelMetric.BatteryPlugged -> "Intent.ACTION_BATTERY_CHANGED: BatteryManager.EXTRA_PLUGGED"
        PanelMetric.WifiSignal -> "ConnectivityManager network callback → WifiInfo.getRssi()"
        PanelMetric.CellSignal -> "TelephonyManager → SignalStrength.getLevel()"
        PanelMetric.NetworkRx, PanelMetric.NetworkTx -> {
            val direction = if (metric == PanelMetric.NetworkRx) "Rx" else "Tx"
            when (draft.network.channel(metric)) {
                NetworkChannel.All -> "TrafficStats.getTotal${direction}Bytes()"
                NetworkChannel.Mobile -> "TrafficStats.getMobile${direction}Bytes()"
                NetworkChannel.WiFi -> "TrafficStats.getTotal${direction}Bytes() − TrafficStats.getMobile${direction}Bytes()"
            }
        }
        PanelMetric.DataUsage -> "NetworkStatsManager.querySummaryForDevice(TYPE_MOBILE, TYPE_WIFI) → Bucket"
        PanelMetric.NetworkTransport -> "ConnectivityManager.registerDefaultNetworkCallback() → NetworkCapabilities"
        PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> resources.getString(R.string.src_api_storage)
        PanelMetric.Clock -> resources.getString(R.string.src_api_clock)
        PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature ->
            shell("dumpsys thermalservice (thermal HAL)")
        PanelMetric.AmbientTemperature -> "SensorManager: Sensor.TYPE_AMBIENT_TEMPERATURE"
        PanelMetric.DiskRead, PanelMetric.DiskWrite -> when (draft.diskMethod) {
            DiskMethod.DiskStatistics -> shell("/proc/diskstats")
            DiskMethod.PagingCounters -> shell("/proc/vmstat: pgpgin, pgpgout")
        }
        PanelMetric.CpuFrequency -> "/sys/devices/system/cpu/cpufreq/${draft.cpuPolicy}/scaling_cur_freq"
        PanelMetric.CpuHeadroom -> "SystemHealthManager.getCpuHeadroom()"
        PanelMetric.GnssSatellites -> "LocationManager.registerGnssStatusCallback() → GnssStatus"
        PanelMetric.CpuProcess -> "Process.getElapsedCpuTime()"
        PanelMetric.Notifications -> "NotificationListenerService.getActiveNotifications() → StatusBarNotification, Ranking"
        else -> null
    }
}
