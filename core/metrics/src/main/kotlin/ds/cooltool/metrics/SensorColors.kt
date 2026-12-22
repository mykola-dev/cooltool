package ds.cooltool.metrics

/** Members of the default chooser palette: a hue at its vivid or soft saturation. */
private fun vivid(hue: Int) = HsvColor(hue.toFloat(), .85f, 1f).argb()
private fun soft(hue: Int) = HsvColor(hue.toFloat(), .45f, 1f).argb()

/**
 * The fixed starting color of every built-in sensor, grouped by family: CPU sky blue, memory
 * violet, storage blue, battery green to yellow, temperatures orange to rose, download and read
 * turquoise against upload and write magenta. Vivid red is left to alerts.
 */
private val BuiltInColors: Map<PanelMetric, Long> = mapOf(
    PanelMetric.CpuSystem to vivid(195),
    PanelMetric.CpuProcess to soft(195),
    PanelMetric.CpuFrequency to vivid(212),
    PanelMetric.CpuHeadroom to soft(212),
    PanelMetric.MemoryAvailable to vivid(272),
    PanelMetric.MemoryTotal to soft(272),
    PanelMetric.StorageAvailable to vivid(232),
    PanelMetric.StorageTotal to soft(232),
    PanelMetric.DiskRead to soft(175),
    PanelMetric.DiskWrite to soft(315),
    PanelMetric.NetworkRx to vivid(175),
    PanelMetric.NetworkTx to vivid(315),
    PanelMetric.WifiSignal to vivid(152),
    PanelMetric.NetworkTransport to soft(152),
    PanelMetric.CellSignal to soft(82),
    PanelMetric.DataUsage to soft(65),
    PanelMetric.BatteryLevel to vivid(125),
    PanelMetric.BatteryStatus to soft(125),
    PanelMetric.BatteryPlugged to vivid(82),
    PanelMetric.BatteryCurrent to vivid(50),
    PanelMetric.BatteryVoltage to vivid(65),
    PanelMetric.BatteryTemperature to soft(28),
    PanelMetric.CpuTemperature to vivid(28),
    PanelMetric.GpuTemperature to soft(0),
    PanelMetric.SkinTemperature to soft(340),
    PanelMetric.AmbientTemperature to soft(50),
    PanelMetric.Audio to vivid(340),
    PanelMetric.Notifications to soft(50),
    PanelMetric.GnssSatellites to DefaultSensorArgb,
    PanelMetric.Clock to 0xFFFFFFFFL,
)

/** Ready-made custom sensors take the color of the family they belong to; Bitcoin is orange. */
private val PresetColors: Map<String, Long> = mapOf(
    CustomPresets.TopProcess.key to soft(195),
    CustomPresets.LoadAverage.key to soft(212),
    CustomPresets.SwapFree.key to soft(272),
    CustomPresets.BatteryCycles.key to soft(125),
    CustomPresets.BatteryCharge.key to vivid(82),
    CustomPresets.ThermalZone.key to soft(28),
    CustomPresets.KyivTemperature.key to soft(50),
    CustomPresets.DisplayRefreshRate.key to soft(232),
    CustomPresets.ForegroundApp.key to soft(152),
    CustomPresets.BitcoinUsd.key to vivid(28),
)

private val CustomColors: List<Long> = BuiltInColors.values.filter { HsvColor.from(it).saturation > 0f }.distinct()

/**
 * The sensor's own starting color, the same on every install. [preset] is a custom sensor's
 * [CustomSensor.preset]; any other custom sensor's color follows from its ID.
 */
fun initialSensorArgb(metric: PanelMetric, preset: String? = null): Long =
    BuiltInColors[metric] ?: PresetColors[preset]
        ?: CustomColors[(metric.storageKey.hashCode() and Int.MAX_VALUE) % CustomColors.size]

/**
 * Stores the starting color of each of [metrics] that has no color of its own. Done once, when a
 * sensor joins a profile and never on placement, so a color reset to the default stays reset.
 */
fun PanelAppearance.withInitialSensorColors(metrics: Collection<PanelMetric> = registry.ids): PanelAppearance {
    val missing = metrics.filter { palette.sensors[it]?.text == null }
    if (missing.isEmpty()) return this
    return copy(palette = palette.copy(sensors = palette.sensors + missing.associateWith {
        (palette.sensors[it] ?: SensorPalette()).copy(text = initialSensorArgb(it, registry.customSensor(it)?.preset))
    }))
}
