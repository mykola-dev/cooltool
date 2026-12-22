package ds.cooltool.metrics

/**
 * The custom sensors every profile shares: source, recipe, base unit and identity in list order.
 * Presentation (range, icon, gauge label, template, display unit, alerts, colors and placement)
 * and sampling intervals stay in each profile.
 *
 * Profiles keep a copy of the library in their appearance so editors work on one profile; the
 * store keeps the copies equal ([withSharedLibrary]) and writes the library once.
 */
data class CustomLibrary(
    val sensors: List<CustomSensor> = emptyList(),
) {
    val ids: List<PanelMetric> get() = sensors.map { it.id }
    operator fun contains(id: PanelMetric) = sensors.any { it.id == id }

    /** Definitions that [other] has and this library does not, appended in order. */
    operator fun plus(other: CustomLibrary): CustomLibrary {
        val known = ids.toHashSet()
        val added = other.sensors.filterNot { it.id in known }
        return if (added.isEmpty()) this else CustomLibrary(sensors + added)
    }
}

/** This appearance's copy of the shared library. */
fun PanelAppearance.customLibrary(): CustomLibrary = CustomLibrary(registry.customSensors)

/**
 * This content with [library] as its custom sensors: sensors no longer in it are deleted with every
 * reference, new ones are added hidden at the end of the order with their starting color, changed ones are replaced (a switch
 * to text retires their plots here too). Each profile keeps its own presentation settings.
 */
fun ProfileContent.withCustomLibrary(library: CustomLibrary): ProfileContent {
    if (appearance.registry.customSensors == library.sensors) return this
    val target = SensorRegistry(library.sensors)
    var content = appearance.registry.customSensors.map { it.id }.filter { it !in target }
        .fold(this) { result, id -> result.deleteCustomSensor(id) }
    // Add hidden sensors in one pass. Only replacements need presentation cleanup.
    val added = mutableListOf<PanelMetric>()
    library.sensors.forEach { sensor ->
        val style = content.appearance
        val old = style.registry.customSensor(sensor.id)
        if (old == null) added += sensor.id
        else if (old != sensor) {
            val range = style.ranges[sensor.id].takeIf { sensor.unit != MetricUnit.Text && old.unit != MetricUnit.Text }
            content = content.copy(appearance = style.withCustomDefinition(sensor, range))
        }
    }
    val style = content.appearance
    return content.copy(appearance = style.copy(
        // The library's order; every profile then lists the same custom sensors.
        registry = target, order = if (added.isEmpty()) style.order else style.order + added,
    ).withInitialSensorColors(added))
}

/** The library all profiles of this collection share (they hold equal copies). */
val ProfileCollection.customLibrary: CustomLibrary get() = active.content.appearance.customLibrary()

/**
 * The collection after a change, with one library again. The active profile's copy (or else the
 * first profile whose copy changed) becomes the library; profiles that were not in [previous]
 * only add sensors the library does not have yet, so a new blank profile never removes sensors
 * and an imported one never replaces a sensor this device already has.
 */
fun ProfileCollection.withSharedLibrary(previous: ProfileCollection): ProfileCollection {
    val base = previous.customLibrary
    val existing = previous.profiles.map { it.id }.toSet()
    fun ProfileContent.library() = appearance.customLibrary()
    val changed = profiles.filter { it.id in existing && it.content.library() != base }
    var library = (changed.firstOrNull { it.id == activeId } ?: changed.firstOrNull())?.content?.library() ?: base
    profiles.filter { it.id !in existing }.forEach { library += it.content.library() }
    if (profiles.all { it.content.library() == library }) return this
    return copy(profiles = profiles.map { profile ->
        val content = profile.content.withCustomLibrary(library)
        if (content == profile.content) profile else profile.copy(revision = profile.revision + 1, content = content)
    })
}

/** Imported content shows none of [ids] (sensors new to this device) until the user turns them on. */
fun ProfileContent.withCustomSensorsHidden(ids: Set<PanelMetric>): ProfileContent {
    if (ids.isEmpty()) return this
    val style = appearance
    val removedPresentation = (style.visibleMetrics + style.gauges + style.historyMetrics).any { it in ids }
    val visible = style.visibleMetrics - ids
    val gauges = style.gauges - ids
    val charts = style.charts.filter { it.metric !in ids }
    return copy(appearance = style.copy(
        visibleMetrics = visible.ifEmpty {
            if (removedPresentation && gauges.isEmpty() && charts.isEmpty()) setOf(PanelMetric.BatteryLevel) else emptySet()
        },
        gauges = gauges, charts = charts,
    ))
}

/** This content with every custom ID renamed by [mapping] (IDs not in it stay). */
fun ProfileContent.withCustomIds(mapping: Map<PanelMetric, PanelMetric>): ProfileContent {
    if (mapping.all { (from, to) -> from == to }) return this
    val style = appearance
    fun remap(id: PanelMetric) = mapping[id] ?: id
    fun <T> Map<PanelMetric, T>.remapped() = entries.associate { remap(it.key) to it.value }
    return copy(
        appearance = style.copy(
            registry = SensorRegistry(style.registry.customSensors.map { it.copy(id = remap(it.id)) }),
            order = style.order.map(::remap),
            disabledMetrics = style.disabledMetrics.map(::remap).toSet(),
            visibleMetrics = style.visibleMetrics.map(::remap).toSet(),
            gauges = style.gauges.map(::remap).toSet(),
            charts = style.charts.map { lane -> lane.metric?.let { lane.copy(source = ChartSource.History(remap(it))) } ?: lane },
            chartSettings = style.chartSettings.mapKeys { (source, _) ->
                if (source is ChartSource.History) ChartSource.History(remap(source.metric)) else source
            },
            ranges = style.ranges.remapped(), readingTemplates = style.readingTemplates.remapped(),
            sensorIcons = style.sensorIcons.remapped(),
            shortLabels = style.shortLabels.remapped(), gaugeWidths = style.gaugeWidths.remapped(),
            displayUnits = style.displayUnits.remapped(),
            alerts = style.alerts.remapped(),
            palette = style.palette.copy(sensors = style.palette.sensors.remapped()),
            gaugeRows = style.gaugeRows.map { it.map(::remap) },
            labelRows = style.labelRows.map { it.map(::remap) },
            labelSpaces = style.labelSpaces.remapped(),
        ),
        sampling = sampling.copy(overrides = sampling.overrides.remapped()),
    )
}
