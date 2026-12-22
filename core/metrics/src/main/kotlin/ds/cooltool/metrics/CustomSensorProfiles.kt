package ds.cooltool.metrics


/** Pure atomic transformations; the ProfileStore commits the returned content once. */
fun ProfileContent.addCustomSensor(sensor: CustomSensor): ProfileContent {
    // Creation is metadata-only and hidden. A later explicit editor will bind sources.
    return copy(appearance = appearance.withCustomSensorAdded(sensor))
}

/** One atomic editor change; numeric→text retires incompatible plot references. */
fun ProfileContent.saveCustomSensor(
    sensor: CustomSensor, label: Boolean, gauge: Boolean, chart: Boolean,
    range: PlotRange?, template: String?,
): ProfileContent {
    require(sensor.recipe != null) { "An executable sensor needs a recipe." }
    val numeric = sensor.recipe.valueKind == CustomValueKind.Number
    require(numeric || !gauge && !chart && range == null) { "Text cannot have plots." }
    require(!(gauge || chart) || range != null) { "Custom plots need explicit bounds." }
    require(template == null || ReadingTemplate.isValid(template))
    val style = appearance
    val exists = sensor.id in style.registry
    val definitions = if (exists) style.registry.customSensors.map { if (it.id == sensor.id) sensor else it }
        else style.registry.customSensors + sensor
    val gauges = (style.gauges - sensor.id) + if (gauge) setOf(sensor.id) else emptySet()
    val lane = ChartSource.History(sensor.id)
    val charts = when {
        !chart -> style.charts.filter { it.source != lane }
        style.charts.any { it.source == lane } -> style.charts
        else -> {
            require(style.charts.size < MaxChartLanes) { "Choose a chart slot to replace first." }
            style.charts + ChartLane(lane)
        }
    }
    val labels = (style.visibleMetrics - sensor.id) + if (label) setOf(sensor.id) else emptySet()
    return copy(appearance = style.copy(
        registry = SensorRegistry(definitions), order = if (exists) style.order else style.order + sensor.id,
        visibleMetrics = labels.ifEmpty {
            if (gauges.isEmpty() && charts.isEmpty()) setOf(PanelMetric.BatteryLevel) else emptySet()
        },
        gauges = gauges, charts = charts,
        chartSettings = if (numeric) style.chartSettings else style.chartSettings - lane,
        ranges = (style.ranges - sensor.id) + if (range != null) mapOf(sensor.id to range) else emptyMap(),
        displayUnits = if (!numeric) style.displayUnits - sensor.id else style.displayUnits,
        alerts = if (!numeric) style.alerts - sensor.id else style.alerts,
        palette = if (numeric) style.palette else style.palette.copy(sensors = style.palette.sensors.mapValues { (id, colors) ->
            if (id == sensor.id) colors.copy(alert = null) else colors
        }.filterValues { it != SensorPalette() }),
        gaugeRows = if (!numeric) style.gaugeRows.map { it - sensor.id }.filter { it.isNotEmpty() } else style.gaugeRows,
        readingTemplates = (style.readingTemplates - sensor.id) +
            if (template == null) emptyMap() else mapOf(sensor.id to template),
    ))
}

fun ProfileContent.deleteCustomSensor(id: PanelMetric): ProfileContent = copy(
    appearance = appearance.withoutCustomSensor(id),
    sampling = sampling.copy(overrides = sampling.overrides - id),
)

/** Editable display bounds for a newly created number without source-provided bounds. */
val DefaultCustomPlotRange = PlotRange(0.0, 100.0)

/** Appends a new definition at the end of the order, with its starting color. Hidden: no label, gauge or chart until chosen. */
fun PanelAppearance.withCustomSensorAdded(sensor: CustomSensor): PanelAppearance {
    require(sensor.id !in registry)
    return copy(registry = SensorRegistry(registry.customSensors + sensor), order = order + sensor.id,
        ranges = if (sensor.unit == MetricUnit.Text) ranges else ranges + (sensor.id to
            (CustomPresets.of(sensor.preset)?.range ?:
                if (sensor.recipe?.binary == true) PlotRange(0.0, 1.0) else DefaultCustomPlotRange)))
        .withInitialSensorColors(listOf(sensor.id))
}

/**
 * Replaces one definition in place and its explicit gauge range. Switching to text retires every
 * plot reference (gauge, chart, range and gauge colors), as text cannot be plotted.
 */
fun PanelAppearance.withCustomDefinition(sensor: CustomSensor, range: PlotRange?): PanelAppearance {
    require(sensor.id.isCustom && sensor.id in registry)
    val id = sensor.id
    val definitions = SensorRegistry(registry.customSensors.map { if (it.id == id) sensor else it })
    if (sensor.unit != MetricUnit.Text) {
        return copy(registry = definitions, ranges = if (range == null) ranges - id else ranges + (id to range),
)
    }
    // One copy: the data class validates plot references against the new registry at once.
    return copy(
        registry = definitions,
        gauges = gauges - id, charts = charts.filter { it.metric != id }, ranges = ranges - id,
        chartSettings = chartSettings - ChartSource.History(id),
        alerts = alerts - id,
        gaugeWidths = gaugeWidths - id, displayUnits = displayUnits - id,
        palette = palette.copy(sensors = palette.sensors.mapValues { (key, colors) ->
            if (key == id) colors.copy(alert = null) else colors
        }.filterValues { it != SensorPalette() }),
        gaugeRows = gaugeRows.map { it - id }.filter { it.isNotEmpty() },
    )
}

/** Removes one custom definition and every appearance reference to it. Sampling overrides are separate. */
fun PanelAppearance.withoutCustomSensor(id: PanelMetric): PanelAppearance {
    require(id.isCustom && id in registry)
    val visible = visibleMetrics - id
    val remainingGauges = gauges - id
    val remainingCharts = charts.filter { it.metric != id }
    return copy(
        registry = SensorRegistry(registry.customSensors.filterNot { it.id == id }),
        order = order - id,
        disabledMetrics = disabledMetrics - id,
        visibleMetrics = visible.ifEmpty {
            if (remainingGauges.isEmpty() && remainingCharts.isEmpty()) setOf(PanelMetric.BatteryLevel) else emptySet()
        },
        gauges = remainingGauges, charts = remainingCharts, ranges = ranges - id,
        chartSettings = chartSettings - ChartSource.History(id),
        alerts = alerts - id,
        readingTemplates = readingTemplates - id, gaugeWidths = gaugeWidths - id,
        sensorIcons = sensorIcons - id,
        shortLabels = shortLabels - id, displayUnits = displayUnits - id,
        palette = palette.copy(sensors = palette.sensors - id),
        gaugeRows = gaugeRows.map { it - id }.filter { it.isNotEmpty() },
        labelRows = labelRows.map { it - id }.filter { it.isNotEmpty() },
        labelSpaces = labelSpaces - id,
    )
}
