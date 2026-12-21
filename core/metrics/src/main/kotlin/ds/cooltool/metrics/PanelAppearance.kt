package ds.cooltool.metrics

import kotlinx.coroutines.flow.Flow

/** Identity only, never a title, list index or source binding. Built-in keys remain unchanged. */
@JvmInline
value class PanelMetric private constructor(val storageKey: String) {
    val isCustom: Boolean get() = storageKey.startsWith("custom_")
    val defaultVisible: Boolean get() = this == BatteryLevel || this == MemoryAvailable

    companion object {
        val BatteryLevel = PanelMetric("battery")
        val BatteryTemperature = PanelMetric("battery_temperature")
        val BatteryVoltage = PanelMetric("battery_voltage")
        val BatteryStatus = PanelMetric("battery_status")
        val MemoryAvailable = PanelMetric("memory")
        val MemoryTotal = PanelMetric("memory_total")
        val BatteryCurrent = PanelMetric("battery_current")
        val BatteryPlugged = PanelMetric("battery_plugged")
        val CpuSystem = PanelMetric("cpu_system")
        val CpuProcess = PanelMetric("cpu_process")
        val CpuHeadroom = PanelMetric("cpu_headroom")
        val CpuFrequency = PanelMetric("cpu_frequency")
        val NetworkRx = PanelMetric("network_rx")
        val NetworkTx = PanelMetric("network_tx")
        val DataUsage = PanelMetric("data_usage")
        val NetworkTransport = PanelMetric("network_transport")
        val WifiSignal = PanelMetric("wifi_signal")
        val CellSignal = PanelMetric("cell_signal")
        val GnssSatellites = PanelMetric("gnss_satellites")
        val StorageAvailable = PanelMetric("storage_available")
        val StorageTotal = PanelMetric("storage_total")
        val Clock = PanelMetric("clock")
        val AmbientTemperature = PanelMetric("ambient_temperature")
        val CpuTemperature = PanelMetric("cpu_temperature")
        val GpuTemperature = PanelMetric("gpu_temperature")
        val SkinTemperature = PanelMetric("skin_temperature")
        val DiskRead = PanelMetric("disk_read")
        val DiskWrite = PanelMetric("disk_write")
        val Notifications = PanelMetric("notifications")
        val Audio = PanelMetric("audio")

        /** Built-ins only; dynamic consumers use SensorRegistry.ids. */
        val entries = listOf(
            CpuSystem, MemoryAvailable, MemoryTotal, BatteryLevel, BatteryStatus, BatteryCurrent,
            BatteryVoltage, BatteryTemperature, BatteryPlugged, WifiSignal, CellSignal, NetworkRx, NetworkTx,
            DataUsage, NetworkTransport, StorageAvailable, StorageTotal, Clock,
            CpuTemperature, GpuTemperature, SkinTemperature, AmbientTemperature, DiskRead, DiskWrite,
            CpuFrequency, CpuHeadroom, GnssSatellites, CpuProcess, Notifications, Audio,
        )

        private val builtIns = entries.associateBy { it.storageKey }
        private val customKey = Regex("custom_[0-9a-f]{32}")

        fun fromStorageKey(key: String): PanelMetric = builtIns[key] ?: run {
            require(customKey.matches(key)) { "Invalid sensor ID." }
            PanelMetric(key)
        }

        fun newCustom(): PanelMetric =
            fromStorageKey("custom_" + java.util.UUID.randomUUID().toString().replace("-", ""))
    }
}

data class PanelAppearance(
    val registry: SensorRegistry = SensorRegistry.BuiltIn,
    val visibleMetrics: Set<PanelMetric> = PanelMetric.entries.filter { it.defaultVisible }.toSet(),
    val textSp: Float = 12f,
    /** Panel width in dp; 0 = Auto (natural content width). */
    val widthDp: Int = 0,
    val order: List<PanelMetric> = registry.ids,
    val gauges: Set<PanelMetric> = emptySet(),
    /** Chart lanes, left to right; empty is no chart. */
    val charts: List<ChartLane> = emptyList(),
    val chartSettings: Map<ChartSource, ChartSettings> = emptyMap(),
    /** Space between neighbouring chart lanes. */
    val chartGapDp: Float = 0f,
    val ranges: Map<PanelMetric, PlotRange> = emptyMap(),
    val gaugeHeightDp: Int = 48,
    val gaugeWidthDp: Float? = null,
    val cpuRanges: Map<CpuMethod, PlotRange> = emptyMap(),
    val readingTemplates: Map<PanelMetric, String> = emptyMap(),
    val chartBarWidthDp: Float = 2f,
    /** Chart redraw cadence: one history slot per tick holding the current reading, independent of sampling. */
    val chartMillis: Long = 1_000,
    /** Text units other than native, per sensor (see [displayUnitOptions]). */
    val displayUnits: Map<PanelMetric, DisplayUnit> = emptyMap(),
    val gaugeRows: List<List<PanelMetric>> = emptyList(),
    val labelRows: List<List<PanelMetric>> = emptyList(),
    /** Label column widths; columns past the list use [DefaultLabelColumnWidthDp]. */
    val labelColumnWidthsDp: List<Int> = emptyList(),
    /** Alert thresholds per sensor where they differ from [defaultAlert]. */
    val alerts: Map<PanelMetric, SensorAlert> = emptyMap(),
    val labelHorizontalAlignment: LabelHorizontalAlignment = LabelHorizontalAlignment.Left,
    val labelVerticalAlignment: LabelVerticalAlignment = LabelVerticalAlignment.Top,
    val labelHorizontalPaddingDp: Int = 0,
    val labelVerticalPaddingDp: Int = 0,
    val palette: PanelPalette = PanelPalette(),
    val opacityPercent: Int = 100,
    /** Pass touches to windows below; Android may apply additional window transparency. */
    val bypassTouches: Boolean = true,
    val gaugeSpacingDp: Float = 1f,
    /** Horizontal space between the panel edge and the labels. */
    val textBlockPaddingDp: Int = 4,
    /** Vertical space between the panel edge and the labels. */
    val textBlockVerticalPaddingDp: Int = 4,
    val colorGaugeCaptions: Boolean = false,
    /** What each gauge shows under its bar. */
    val gaugeCaption: GaugeCaption = GaugeCaption.Text,
    /** Which side of the labels the gauge block sits on. */
    val gaugePlacement: GaugePlacement = GaugePlacement.Left,
    /** Vertical bars in rows, or horizontal bars stacked in columns ([gaugeRows] then holds columns). */
    val gaugeOrientation: GaugeOrientation = GaugeOrientation.Vertical,
    /** Bar length without its caption, in [GaugeLengthRange]; null is Auto. */
    val gaugeLengthDp: Int? = null,
    /** The panel is at least this tall; content may make it taller. */
    val minimumHeightDp: Int = 0,
    /** Master switch, independent of the remembered presentation and layout. */
    val disabledMetrics: Set<PanelMetric> = emptySet(),
    val equalizerSource: EqualizerSource = EqualizerSource.Playback,
    /** Microphone FFT size, one of [EqualizerFftSizes]. */
    val equalizerFftSize: Int = EQUALIZER_FFT_SIZE,
    val equalizerPlaybackFftSize: Int = 4096,
    /** Spectrum update interval, one of [EqualizerIntervals]. */
    val equalizerMillis: Int = EQUALIZER_INTERVAL_MILLIS.toInt(),
    val equalizerMinimumHz: Int = EqualizerLowHz,
    val equalizerMaximumHz: Int = EqualizerHighHz,
    /** Positive visual compensation in tenths of a dB per octave, referenced to 1 kHz. */
    val equalizerSlopeTenthsDb: Int = EqualizerSlopeTenthsDb,
    /** Full-height fall time; zero preserves legacy direct frames. New profiles use 1000 ms. */
    val equalizerDecayMillis: Int = 0,
    val audioLevelMode: AudioLevelMode = AudioLevelMode.RMS,
    val audioLevelDecayMillis: Int = DefaultSpectrumDecayMillis,
    val font: PanelFont = PanelFont.System,
    val cornerRadiusDp: Float = 0f,
    /** Gap between label rows; label columns sit side by side without a gap. */
    val textSpacingDp: Int = 6,
    /**
     * Gap between a label's icon and its text, in percent of the text size. Only the sides of the
     * icon that have text get it, so an icon at either end of a label adds no blank edge.
     */
    val iconSpacingPercent: Int = DefaultIconSpacingPercent,
    val fontBold: Boolean = false,
    val fontItalic: Boolean = false,
    /** Outline around panel text, in [TextOutlineStepDp] steps up to [MaxTextOutlineDp]; 0 is off. */
    val textOutlineDp: Float = 0f,
    /** Outline ARGB; null is [DefaultTextOutlineArgb] (black). */
    val textOutlineArgb: Long? = null,
    /** Per-sensor icon name (a Cockpit icon) or [NoIcon]; absent = the sensor's default icon. */
    val sensorIcons: Map<PanelMetric, String> = emptyMap(),
    /** Per-sensor short label ([ShortLabel]) for the gauge caption and `{label}`; absent = the built-in default. Stored as `gaugeLabel`. */
    val shortLabels: Map<PanelMetric, String> = emptyMap(),
    /** Per-sensor gauge bar width; absent = [gaugeWidthDp]. */
    val gaugeWidths: Map<PanelMetric, Float> = emptyMap(),
    /** Free or used part, for sensors with [hasAmountChoice]; absent means Free. */
    val amounts: Map<PanelMetric, AmountShown> = emptyMap(),
    /** Per-sensor text for each fixed value ([TextStates]); only renamed values are stored. */
    val textStates: Map<PanelMetric, Map<String, String>> = emptyMap(),
    /**
     * Space cells reserved right after a label card, in Columns: the card's text may continue
     * into them. They belong to the card, so they move and hide with it.
     */
    val labelSpaces: Map<PanelMetric, Int> = emptyMap(),
) {
    init {
        require(cornerRadiusDp.isHalfStep(0f, 48f) && textSpacingDp in 0..24)
        require(iconSpacingPercent in 0..MaxIconSpacingPercent)
        require(sensorIcons.keys.all { it in registry } &&
            sensorIcons.values.all { it.length in 1..32 && it.all(Char::isLetterOrDigit) })
        require(shortLabels.keys.all { it in registry } && shortLabels.values.all(ShortLabel::isValid))
        require(disabledMetrics.all { it in registry })
        require(palette.sensors.keys.all { it in registry })
        require(palette.sensors.all { (id, colors) -> supportsPlot(id, registry) || colors.alert == null })
        require(textSp.isHalfStep(1f, 64f))
        require(opacityPercent in 0..100 && minimumHeightDp in 0..600)
        require(gaugeSpacingDp.isHalfStep(0f, 16f) && textBlockPaddingDp in 0..24 &&
            textBlockVerticalPaddingDp in 0..24)
        require(textOutlineDp.isOutlineStep())
        require(textOutlineArgb == null || textOutlineArgb in 0..0xFFFFFFFFL)
        require(widthDp in 0..600 && gaugeHeightDp in 10..120)
        require(order.size == registry.ids.size && order.toSet() == registry.ids.toSet())
        require((visibleMetrics + gauges + ranges.keys + readingTemplates.keys + alerts.keys).all { it in registry })
        require(gauges.all { supportsPlot(it, registry) })
        require(charts.size <= MaxChartLanes && charts.map { it.source }.distinct().size == charts.size)
        require(historyMetrics.all { it in registry && supportsPlot(it, registry) })
        require(chartSettings.keys.all { it == ChartSource.Equalizer ||
            (it is ChartSource.History && it.metric in registry && supportsPlot(it.metric, registry)) })
        require(chartGapDp.isHalfStep(0f, MaxChartGapDp))
        require(ranges.keys.all { supportsPlot(it, registry) })
        require(gaugeWidthDp == null || gaugeWidthDp.isHalfStep(1f, 48f))
        require(gaugeLengthDp == null || gaugeLengthDp in GaugeLengthRange)
        require(gaugeWidths.all { (metric, width) -> metric in registry && width.isHalfStep(1f, 48f) })
        require(textStates.all { (metric, names) -> TextStates.isValid(metric, names) })
        require(amounts.keys.all(::hasAmountChoice))
        require(cpuRanges.keys.all { it.unit != MetricUnit.Percent })
        require(readingTemplates.values.all(ReadingTemplate::isValid))
        require(chartBarWidthDp.isHalfStep(MinChartBarWidthDp, 12f))
        require(equalizerFftSize in EqualizerFftSizes && equalizerMillis in EqualizerIntervals)
        require(equalizerPlaybackFftSize in EqualizerFftSizes)
        require(equalizerMinimumHz in EqualizerLowHz until equalizerMaximumHz && equalizerMaximumHz <= EqualizerHighHz)
        require(equalizerSlopeTenthsDb in 0..45)
        require(equalizerDecayMillis in 0..MaxSpectrumDecayMillis)
        require(audioLevelDecayMillis in 0..MaxSpectrumDecayMillis)
        require(chartMillis in 250..MaxIntervalMillis)
        require(displayUnits.all { (metric, unit) -> unit in displayUnitOptions(metric, registry) })
        require(labelColumnWidthsDp.all { it in LabelColumnWidthRange })
        require(labelSpaces.all { (metric, count) -> metric in registry && count in 1..MaxLabelSpaces })
        require(labelHorizontalPaddingDp in 0..24 && labelVerticalPaddingDp in 0..24)
        require(alerts.keys.all { supportsPlot(it, registry) })
        listOf(gaugeRows, labelRows).forEach { rows ->
            val ids = rows.flatten()
            require(rows.all { it.isNotEmpty() } && ids.distinct().size == ids.size)
            require(ids.all { it in registry })
        }
        require(gaugeRows.flatten().all { supportsPlot(it, registry) })
    }

    companion object {
        /**
         * A newly created profile's appearance: bold outlined text, 10 dp gauges with
         * gauge-colored captions, 2 dp corners and no vertical text padding or spacing.
         */
        fun fresh(): PanelAppearance = PanelAppearance(
            equalizerDecayMillis = DefaultSpectrumDecayMillis, fontBold = true, amounts = mapOf(
                PanelMetric.MemoryAvailable to AmountShown.Used, PanelMetric.StorageAvailable to AmountShown.Used,
            ),
            gaugeWidthDp = 10f, cornerRadiusDp = 2f, textSpacingDp = 0, textOutlineDp = .6f, colorGaugeCaptions = true,
        ).withTextPadding(horizontal = 4, vertical = 0)
    }

    fun withTextPadding(horizontal: Int, vertical: Int): PanelAppearance =
        copy(textBlockPaddingDp = horizontal, textBlockVerticalPaddingDp = vertical)

    fun withVisibility(metric: PanelMetric, visible: Boolean) = copy(
        visibleMetrics = if (visible) visibleMetrics + metric else visibleMetrics - metric,
        disabledMetrics = if (visible) disabledMetrics - metric else disabledMetrics,
        // Spaces belong to a placed card, never to its entry in the chooser.
        labelSpaces = if (!visible || metric !in visibleMetrics) labelSpaces - metric else labelSpaces,
        labelRows = rowsAfterSelection(metric, gauge = false, included = visible),
    ).let { next ->
        if (!visible && metric in visibleMetrics) next.withUnusedSensorDisabled(metric) else next
    }

    /** New profiles: only sensors placed on the panel (label, gauge or chart) stay on; every other listed one is off. */
    fun withUnplacedSensorsDisabled(): PanelAppearance {
        val placed = visibleMetrics + gauges + charts.map { it.metric ?: PanelMetric.Audio }
        return copy(disabledMetrics = listedSensors.filterNot { it in placed }.toSet())
    }

    fun withSensorEnabled(metric: PanelMetric, enabled: Boolean): PanelAppearance {
        require(metric in registry)
        return copy(disabledMetrics = if (enabled) disabledMetrics - metric else disabledMetrics + metric,
            chartSettings = if (enabled) chartSettings else chartSettings + charts.filter { it.source == metric.chartSource() }
                .associate { it.source to chartSettings(it.source).copy(color = it.color) }.filterValues { it != ChartSettings() },
            charts = if (enabled) charts else charts.filter { it.source != metric.chartSource() })
    }

    fun withGauge(metric: PanelMetric, included: Boolean): PanelAppearance = copy(
        gauges = if (included) gauges + metric else gauges - metric,
        disabledMetrics = if (included) disabledMetrics - metric else disabledMetrics,
        gaugeRows = rowsAfterSelection(metric, gauge = true, included = included),
    ).let { next ->
        if (!included && metric in gauges) next.withUnusedSensorDisabled(metric) else next
    }

    internal fun withUnusedSensorDisabled(metric: PanelMetric): PanelAppearance =
        if (metric !in visibleMetrics && metric !in gauges && charts.none { it.source == metric.chartSource() }) {
            withSensorEnabled(metric, false)
        } else this


    fun labelColumnWidth(index: Int): Int = labelColumnWidthsDp.getOrElse(index) { DefaultLabelColumnWidthDp }

    /** Cells a label card occupies in Columns: itself and its Space cells. */
    fun labelCells(metric: PanelMetric): Int = 1 + (labelSpaces[metric] ?: 0)

    /** The first column of each card in a label row. */
    fun labelColumnStarts(row: List<PanelMetric>): List<Int> =
        row.runningFold(0) { column, metric -> column + labelCells(metric) }.dropLast(1)

    fun labelRowCells(row: List<PanelMetric>): Int = row.sumOf(::labelCells)

    /** Columns of the label grid: its widest row, Space cells included. */
    val labelColumnCount: Int get() = rows(false).maxOfOrNull(::labelRowCells) ?: 0

    /** Panel width of [cells] columns starting at [start]; columns have no gaps between them. */
    fun labelSpanWidthDp(start: Int, cells: Int): Int =
        (start until start + cells).sumOf(::labelColumnWidth)

    /** Sets the Space cells after a visible label card; zero removes them. */
    fun withLabelSpaces(metric: PanelMetric, count: Int): PanelAppearance {
        require(metric in visibleMetrics && count in 0..MaxLabelSpaces)
        return copy(labelSpaces = if (count == 0) labelSpaces - metric else labelSpaces + (metric to count))
    }

    /** Only this column changes; downstream columns translate without borrowing width. */
    fun withLabelColumnWidth(index: Int, width: Int): PanelAppearance {
        require(index >= 0 && width in LabelColumnWidthRange)
        val widths = List(maxOf(labelColumnWidthsDp.size, index + 1)) { labelColumnWidth(it) }.toMutableList()
        widths[index] = width
        return copy(labelColumnWidthsDp = widths)
    }

    /** Resolve stored layout and any selections without explicit placement. */
    fun rows(gauge: Boolean): List<List<PanelMetric>> {
        val selected = if (gauge) gauges else visibleMetrics
        val stored = if (gauge) gaugeRows else labelRows
        val rows = stored.map { row -> row.filter { it in selected } }.filter { it.isNotEmpty() }
        val placed = stored.flatten().toSet()
        val missing = order.filter { it in selected && it !in placed }
        return if (rows.isEmpty()) listOf(missing).filter { it.isNotEmpty() }
        else rows.dropLast(1) + listOf(rows.last() + missing)
    }

    /** Explicit selection forgets removed positions and appends to the first shortest row. */
    private fun rowsAfterSelection(metric: PanelMetric, gauge: Boolean, included: Boolean): List<List<PanelMetric>> {
        val selected = if (gauge) gauges else visibleMetrics
        if (included && metric in selected) return if (gauge) gaugeRows else labelRows
        val current = rows(gauge).map { it - metric }.filter { it.isNotEmpty() }
        if (!included) return current
        val next = current.map { it.toMutableList() }.toMutableList()
        if (next.isEmpty()) next.add(mutableListOf())
        // One label is ambiguous: prefer two rows. Multiple labels in one row
        // are an explicit horizontal layout. Gauges never create extra rows/columns.
        if (!gauge && next.size == 1 && next.single().size <= 1) next.add(mutableListOf())
        val target = next.indices.minBy { next[it].size }
        next[target].add(metric)
        return next.filter { it.isNotEmpty() }.map { it.toList() }
    }

    /** Target index is an insertion boundary in the row BEFORE removing the source. */
    fun moveCard(metric: PanelMetric, gauge: Boolean, targetRow: Int, targetIndex: Int): PanelAppearance {
        val current = rows(gauge)
        require(current.any { metric in it } && targetRow in 0..current.size)
        val sourceRow = current.indexOfFirst { metric in it }
        val sourceIndex = current[sourceRow].indexOf(metric)
        val result = current.map { it.toMutableList() }.toMutableList()
        if (targetRow == result.size) result.add(mutableListOf())
        require(targetIndex in 0..result[targetRow].size)
        result[sourceRow].remove(metric)
        val index = targetIndex - if (sourceRow == targetRow && sourceIndex < targetIndex) 1 else 0
        result[targetRow].add(index, metric)
        val next = result.filter { it.isNotEmpty() }.map { it.toList() }
        return copy(
            gaugeRows = if (gauge) next else rows(true),
            labelRows = if (gauge) rows(false) else next,
        )
    }

    fun withRows(gauge: Boolean, rows: List<List<PanelMetric>>): PanelAppearance {
        val compact = rows.filter { it.isNotEmpty() }
        val ids = compact.flatten()
        require(ids.size == ids.distinct().size && ids.toSet() == if (gauge) gauges else visibleMetrics)
        return copy(
            gaugeRows = if (gauge) compact else rows(true),
            labelRows = if (gauge) rows(false) else compact,
        )
    }

    /** Sensors in the order every list and picker shows them: built-ins in catalog order, then custom. */
    val listedSensors: List<PanelMetric> get() = registry.catalogSensors()

    val requestedMetrics: Set<PanelMetric> get() {
        val plots = (gauges + historyMetrics) - disabledMetrics
        return (visibleMetrics - disabledMetrics) + plots + capacityUsers().mapNotNull(::capacityMetric)
    }

    /** Sensors whose gauge/chart scale or Percent text divides by a measured total. */
    private fun capacityUsers(): Set<PanelMetric> {
        val plots = (gauges + historyMetrics) - disabledMetrics
        return plots + ((visibleMetrics - disabledMetrics).filter {
            displayUnits[it] == DisplayUnit.Percent || amountShown(it) == AmountShown.Used
        })
    }

    fun samplingIntervals(settings: SamplingSettings): Map<PanelMetric, Long> {
        val plots = (gauges + historyMetrics) - disabledMetrics
        val labels = visibleMetrics - disabledMetrics
        val result = (labels + plots).associateWith {
            if (it == PanelMetric.Audio) equalizerMillis.toLong() else settings.effectiveMillis(it, registry)
        }.toMutableMap()
        capacityUsers().forEach { metric ->
            val total = capacityMetric(metric)?.takeIf { it != metric }
            if (total != null && total !in labels && total !in plots) {
                result[total] = minOf(result[total] ?: Long.MAX_VALUE, settings.effectiveMillis(metric))
            }
        }
        return result
    }

    fun moveVisible(metric: PanelMetric, delta: Int): PanelAppearance {
        val visible = order.filter { it in visibleMetrics }
        val from = visible.indexOf(metric)
        val to = from + delta
        if (from < 0 || to !in visible.indices) return this
        val other = visible[to]
        val reordered = order.toMutableList()
        val first = order.indexOf(metric)
        val second = order.indexOf(other)
        reordered[first] = other
        reordered[second] = metric
        return copy(order = reordered)
    }
}

/** Label column width limits, in panel dp. */
val LabelColumnWidthRange = 22..600
const val DefaultLabelColumnWidthDp = 80
/** Space cells one label card may reserve. */
const val MaxLabelSpaces = 15

/** Gauge bar width limits, shared by the panel-wide and per-sensor settings. */
val GaugeWidthRange = 1..48

/** Gauge bar width when the panel has none set: a plain dp value, independent of text size. */
const val DefaultGaugeWidthDp = 16f

/** The sensor's own bar width, else the panel's, else [DefaultGaugeWidthDp]. */
fun PanelAppearance.gaugeWidth(metric: PanelMetric): Float = gaugeWidths[metric] ?: globalGaugeWidth

/** The panel's shared bar width: the stored one, else [DefaultGaugeWidthDp]. */
val PanelAppearance.globalGaugeWidth: Float get() = gaugeWidthDp ?: DefaultGaugeWidthDp

/** Whether the sensor has a unit to show with `{units}`. */
fun PanelAppearance.hasUnits(metric: PanelMetric): Boolean =
    registry.customSensor(metric)?.let { !it.recipe?.suffix.isNullOrEmpty() }
        ?: (registry[metric].unit.symbol.isNotEmpty() || displayUnitOptions(metric, registry).isNotEmpty())

/** The label template used when the user has not set one. */
fun PanelAppearance.defaultTemplate(metric: PanelMetric): String =
    if (hasUnits(metric)) ReadingTemplate.Default else ReadingTemplate.DefaultWithoutUnits

/** Declaration order is the UI order; Columns is the default. */
/** Under-bar gauge caption. */
enum class GaugeCaption { None, Text, Icon }

/** The side of the labels the gauge block sits on. Storage names; never rename. */
enum class GaugePlacement { Left, Top, Right, Bottom;
    /** Above or below the labels: the block shares the panel width with them. */
    val stacked: Boolean get() = this == Top || this == Bottom
}

/** Bar direction. Horizontal bars fill left to right, captions on their left. */
enum class GaugeOrientation { Vertical, Horizontal }

/** Fixed gauge bar length limits, caption excluded. */
val GaugeLengthRange = 8..240

/** Auto length of horizontal bars beside the labels, where nothing gives them a length. */
const val AutoHorizontalGaugeLengthDp = 48

/** Gauge caption text: 1–3 visible characters (code points), no line breaks or controls. */
object ShortLabel {
    const val MaxLength = 3

    fun isValid(text: String): Boolean = text.isNotBlank() && text == text.trim() &&
        text.codePointCount(0, text.length) <= MaxLength && text.none { it.isISOControl() }

    /** Keeps the first [MaxLength] code points of [input], dropping controls and line breaks. */
    fun clamp(input: String): String {
        val clean = input.filterNot { it.isISOControl() }
        val end = clean.offsetByCodePoints(0, minOf(MaxLength, clean.codePointCount(0, clean.length)))
        return clean.substring(0, end)
    }
}

/**
 * The sensor's short label, shown under its gauge and as `{label}` in its text template:
 * the user's own, else the CPU method prefix or the sensor's built-in default.
 */
fun PanelAppearance.shortLabel(metric: PanelMetric, cpuMethod: CpuMethod? = null): String =
    shortLabels[metric] ?: cpuMethod?.prefix ?: registry[metric].shortLabel

/** Stores the sensor's short [label]; null or the [default] text clears the override. */
fun PanelAppearance.withShortLabel(metric: PanelMetric, label: String?, default: String): PanelAppearance =
    copy(shortLabels = if (label == null || label == default) shortLabels - metric else shortLabels + (metric to label))

/** [PanelAppearance.sensorIcons] value hiding the icon. */
const val NoIcon = "None"


interface AppearanceStore {
    val appearance: Flow<PanelAppearance>
    suspend fun save(appearance: PanelAppearance)
}

/** Exact half-unit settings; reject non-finite and off-grid imported numbers. */
internal fun Float.isHalfStep(minimum: Float, maximum: Float) =
    isFinite() && this in minimum..maximum && this * 2 == kotlin.math.floor(this * 2)

const val MaxTextOutlineDp = 4f
const val TextOutlineStepDp = .2f

/** A multiple of [TextOutlineStepDp] in 0..[MaxTextOutlineDp], within float rounding. */
internal fun Float.isOutlineStep(): Boolean = isFinite() && this in 0f..MaxTextOutlineDp &&
    kotlin.math.abs(this / TextOutlineStepDp - kotlin.math.round(this / TextOutlineStepDp)) < 1e-3f
const val DefaultTextOutlineArgb = 0xFF000000L
const val MinChartBarWidthDp = .5f

/** About a space's width in most faces, as a percent of the text size. */
const val DefaultIconSpacingPercent = 25
const val MaxIconSpacingPercent = 100
