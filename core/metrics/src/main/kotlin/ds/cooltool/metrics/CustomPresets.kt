package ds.cooltool.metrics

/**
 * Ready-made custom sensors, reviewed from the legacy app's custom-label presets
 * (`Constants.CUSTOM_PATHS`/`CUSTOM_REGEXES`). Kept: free swap from `/proc/meminfo` and the generic
 * thermal zone temperature (cached RAM, the zone type and Thermal status were withdrawn in 2026-12). Retired: SoC-specific 2012 paths (OMAP, Tegra debugfs, s5p-tmu, cpu_temp),
 * outside today's allowlist; battery voltage and CPU frequency, already built-in sensors;
 * and the `/mnt/sdcard` log file, replaced by an explicitly selected SAF document.
 * A preset is an ordinary editable/deletable custom sensor once added; readability is
 * device-specific (thermal zones are commonly denied to ordinary apps on Android 10+).
 */
data class CustomPreset(
    val key: String,
    val title: String,
    val prefix: String,
    val location: String?,
    val recipe: CustomRecipe,
    val range: PlotRange? = if (recipe.valueKind == CustomValueKind.Number) DefaultCustomPlotRange else null,
    /** A Cockpit icon name for the sensor's default icon; null keeps the generic gauge. */
    val icon: String? = null,
    /** The sensor's own update interval when added; null follows the global interval. Process presets follow the Process run interval instead. */
    val refreshMillis: Long? = null,
) {
    val unit get() = if (recipe.valueKind == CustomValueKind.Text) MetricUnit.Text else MetricUnit.Scalar

    fun sensor(id: PanelMetric = PanelMetric.newCustom()) = CustomSensor(
        id, title, prefix, unit, recipe, location?.let { CustomBinding(recipe.sourceKind, it) }, key,
    )
}

object CustomPresets {
    val SwapFree = CustomPreset(
        "swap-free", "Free swap", "SW", "/proc/meminfo",
        CustomRecipe(pattern = "(?m)^SwapFree:\\s+(\\d+) kB", formula = "x/1024", suffix = "MiB", decimals = 0),
        icon = "Memory",
    )
    val ThermalZone = CustomPreset(
        "thermal-zone0", "Thermal zone 0", "TZ", "/sys/class/thermal/thermal_zone0/temp",
        CustomRecipe(pattern = "(-?\\d+)", formula = "x/1000", suffix = "°C", decimals = 1),
        PlotRange(20.0, 100.0), icon = "Temperature",
    )

    /**
     * The busiest process from toybox top run through Shell Link. top's output differs between
     * devices, so this is an ordinary, editable custom sensor rather than a built-in decoder.
     * Step 1 skips leading lines of top itself (and toybox), which sampling makes busy, and takes
     * the name from the next "name percent" line. Step 2 shortens a kernel thread, which top lists
     * in brackets, to its base name ("[kworker/u16:3-events]" → "kworker"); step 3 a package to
     * its last part ("com.google.android.gms" → "gms").
     */
    val TopProcess = CustomPreset(
        "top-process", "Top process", "TP", ShellProgram.Top.line(),
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = TopPattern, replacement = "\$1",
            valueKind = CustomValueKind.Text, decimals = 0,
            steps = listOf(RecipeStep("""^\[([^\]/:]+)""", "\$1"), RecipeStep("""[^.]+$""", "\$0"))),
        icon = "Cpu",
    )

    /** Battery charge cycles from `dumpsys battery`; Android 14+ reports them, older builds lack the line. */
    val BatteryCycles = CustomPreset(
        "battery-cycles", "Battery cycles", "BY", "dumpsys battery",
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = """(?i)cycle count:\s*(\d+)""", decimals = 0),
        icon = "Battery",
    )

    /** Remaining charge from `dumpsys battery`'s charge counter (µAh), in mAh. */
    val BatteryCharge = CustomPreset(
        "battery-charge", "Battery charge", "BQ", "dumpsys battery",
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = """Charge counter:\s*(\d+)""",
            formula = "x/1000", suffix = "mAh", decimals = 0),
        icon = "Battery",
    )

    /** The focused app's package from `dumpsys window displays`, shortened to its last part. */
    val ForegroundApp = CustomPreset(
        "foreground-app", "Foreground app", "FA", "dumpsys window displays",
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = """mCurrentFocus=Window\{\S+ u\d+ ([^/}\s]+)""",
            replacement = "\$1", valueKind = CustomValueKind.Text, decimals = 0,
            steps = listOf(RecipeStep("""[^.]+$""", "\$0"))),
        icon = "Panel",
    )

    /** The 1-minute system load average from `uptime`, in runnable tasks (not normalized to CPU count). */
    val LoadAverage = CustomPreset(
        "load-average", "Load average", "LA", "uptime",
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = """load average:\s*([0-9.]+)""", decimals = 2),
        icon = "Cpu",
    )

    /**
     * The rate the display currently renders at, from SurfaceFlinger's display section (~3 KB).
     * On adaptive displays it drops when the screen is idle, so it follows what is shown, but it is
     * the display's rate, not an app's frame count. Older builds without `renderRate` stay Unavailable.
     */
    val DisplayRefreshRate = CustomPreset(
        "display-refresh-rate", "Refresh rate", "FR", "dumpsys SurfaceFlinger --displays",
        CustomRecipe(sourceKind = CustomSourceKind.Process, pattern = """renderRate=([0-9.]+)""", suffix = "Hz", decimals = 0),
        icon = "Panel",
    )

    /**
     * Kyiv's air temperature from Open-Meteo (free, no key, refreshed every 10 minutes). The regex
     * starts at the "current" object so the "current_units" one before it is not read.
     */
    val KyivTemperature = CustomPreset(
        "kyiv-temperature", "Kyiv temperature", "KT",
        "https://api.open-meteo.com/v1/forecast?latitude=50.45&longitude=30.52&current=temperature_2m",
        CustomRecipe(sourceKind = CustomSourceKind.Http, pattern = "\"current\":\\{[^}]*\"temperature_2m\":(-?[0-9.]+)",
            suffix = "°C", decimals = 1),
        PlotRange(-20.0, 40.0), icon = "Temperature", refreshMillis = MaxIntervalMillis,
    )

    /** Kraken BTC/USD last trade. Text-only regex steps truncate dollars to whole thousands. */
    val BitcoinUsd = CustomPreset(
        "bitcoin-usd", "Bitcoin (USD)", "₿", "https://api.kraken.com/0/public/Ticker?pair=XBTUSD",
        CustomRecipe(sourceKind = CustomSourceKind.Http,
            pattern = """(?s)"XXBTZUSD"\s*:\s*\{[^}]*"c"\s*:\s*\[\s*"([0-9]+)(?:\.[0-9]+)?"\s*,""",
            valueKind = CustomValueKind.Text, decimals = 0,
            steps = listOf(RecipeStep("^([0-9]+)[0-9]{3}$", "\$1k"), RecipeStep("^[0-9]{1,3}$", "0k"))),
        icon = "Chart", refreshMillis = 60_000,
    )

    private const val TopPattern = """(?m)^(?:\s*(?:top|toybox)[ \t]+[0-9.]+\s*\n)*\s*(\S+)[ \t]+[0-9.]+"""

    /** Every ready-made sensor; a sensor made from one can be reset to it. */
    val all = listOf(TopProcess, BatteryCycles, KyivTemperature, DisplayRefreshRate, ForegroundApp,
        BatteryCharge, ThermalZone, LoadAverage, SwapFree, BitcoinUsd)

    fun of(key: String?) = all.firstOrNull { it.key == key }
}

/**
 * Catalog order is independent of the panel's manually arranged rows and columns: built-in sensors
 * in their catalog order, then custom sensors in the profile's stored (user-arranged) order.
 */
fun SensorRegistry.catalogSensors(): List<PanelMetric> =
    (ids.filterNot { it.isCustom } + customSensors.map { it.id }).filter { this[it].listed }

/** Comparable form of a recipe: the first step's output spelled out and the hidden portable note left out. */
fun CustomRecipe.normalized() = copy(replacement = firstWith(), instructions = "")

/** True when the custom sensor [id] was made from a known preset and can be reset to it. */
fun PanelAppearance.hasPreset(id: PanelMetric) =
    CustomPresets.of(registry.customSensor(id)?.preset) != null

/** True when restoring the preset would change its definition, range or preset-provided icon. */
fun PanelAppearance.differsFromPreset(id: PanelMetric): Boolean {
    val sensor = registry.customSensor(id) ?: return false
    val preset = CustomPresets.of(sensor.preset) ?: return false
    val original = preset.sensor(id)
    return sensor.copy(recipe = sensor.recipe?.normalized()) != original.copy(recipe = original.recipe?.normalized()) ||
        ranges[id] != preset.range || (preset.icon != null && sensorIcons[id] != preset.icon)
}

/** The sensor made from a preset back to that preset's definition, range and icon. */
fun PanelAppearance.withPresetRestored(id: PanelMetric): PanelAppearance {
    val sensor = registry.customSensor(id) ?: return this
    val preset = CustomPresets.of(sensor.preset) ?: return this
    val restored = withCustomDefinition(preset.sensor(id), preset.range)
    return preset.icon?.let { restored.copy(sensorIcons = restored.sensorIcons + (id to it)) } ?: restored
}

/** Adds [presets] as new, enabled custom sensors that are not in the panel layout. No IO. */
fun ProfileContent.withCustomPresets(presets: List<CustomPreset> = CustomPresets.all): ProfileContent {
    var style = appearance
    var rates = sampling.overrides
    presets.forEach { preset ->
        val sensor = preset.sensor()
        preset.refreshMillis?.takeIf { preset.recipe.sourceKind != CustomSourceKind.Process }?.let { rates = rates + (sensor.id to RefreshRate.Custom(it)) }
        style = style.withCustomSensorAdded(sensor).let { added ->
            added.copy(
                ranges = preset.range?.let { added.ranges + (sensor.id to it) } ?: added.ranges,
                sensorIcons = preset.icon?.let { added.sensorIcons + (sensor.id to it) } ?: added.sensorIcons,
            )
        }
    }
    return copy(appearance = style, sampling = sampling.copy(overrides = rates))
}

/**
 * Gives every sensor a distinct opaque swatch, cycling only after all are used. Panel layout
 * order first (labels, then gauges), then the remaining catalog order, so visible neighbors differ.
 * Transparent or translucent swatches are skipped. An empty palette changes nothing.
 */
fun PanelAppearance.withDistributedColors(swatches: List<Long>): PanelAppearance {
    val colors = swatches.filter { it ushr 24 == 0xFFL }.distinct()
    if (colors.isEmpty()) return this
    val sequence = (rows(false).flatten() + rows(true).flatten() + order).distinct()
    // Palettes are sorted by hue, so step through them by a stride near n/φ that is coprime with n:
    // every swatch is used once per cycle and consecutive sensors land far apart on the hue wheel.
    val n = colors.size
    fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    val stride = (maxOf(1, (n * 0.382).toInt())..n).firstOrNull { gcd(it, n) == 1 } ?: 1
    var result = this
    sequence.forEachIndexed { index, metric ->
        val color = colors[(index * stride) % n]
        result = result.withSensorColor(metric, SensorColorChannel.Color, color)
    }
    return result
}
