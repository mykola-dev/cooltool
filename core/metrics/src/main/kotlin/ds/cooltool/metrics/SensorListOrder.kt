package ds.cooltool.metrics

/**
 * The Sensors list arranged by the user: sensors named in [order] (storage keys) first, in that
 * order; the rest, e.g. built-in sensors added by a later version, follow in their own order.
 */
fun List<PanelMetric>.arrangedBy(order: List<String>): List<PanelMetric> {
    if (order.isEmpty()) return this
    val rank = order.withIndex().associate { it.value to it.index }
    return sortedBy { rank[it.storageKey] ?: Int.MAX_VALUE }
}

/** [this] with the item at [from] moved to [to]; out-of-range moves leave it unchanged. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Moves the custom sensor [id] to [index] in the custom list; the panel layout is not changed. */
fun PanelAppearance.withCustomSensorMoved(id: PanelMetric, index: Int): PanelAppearance {
    val sensors = registry.customSensors
    val moved = sensors.moved(sensors.indexOfFirst { it.id == id }, index)
    return if (moved == sensors) this else copy(registry = SensorRegistry(moved))
}

/**
 * A copy of the custom sensor [id] named [title] with the ID [copyId], right after it in the list:
 * the same source, recipe and per-sensor style under a new identity. The copy is off and not on
 * the panel. Its refresh rate is copied separately ([withCustomSensorDuplicated] on content).
 */
fun PanelAppearance.withCustomSensorDuplicated(id: PanelMetric, title: String, copyId: PanelMetric): PanelAppearance {
    val sensors = registry.customSensors
    val index = sensors.indexOfFirst { it.id == id }
    require(index >= 0 && copyId.isCustom && copyId !in registry)
    val duplicate = sensors[index].copy(id = copyId, title = title)
    fun <T> Map<PanelMetric, T>.copied(): Map<PanelMetric, T> = this[id]?.let { this + (copyId to it) } ?: this
    val orderIndex = order.indexOf(id)
    return copy(
        registry = SensorRegistry(sensors.toMutableList().apply { add(index + 1, duplicate) }),
        order = if (orderIndex < 0) order + copyId else order.toMutableList().apply { add(orderIndex + 1, copyId) },
        disabledMetrics = disabledMetrics + copyId,
        ranges = ranges.copied(), readingTemplates = readingTemplates.copied(),
        sensorIcons = sensorIcons.copied(), shortLabels = shortLabels.copied(),
        gaugeWidths = gaugeWidths.copied(),
        displayUnits = displayUnits.copied(), alerts = alerts.copied(),
        palette = palette.copy(sensors = palette.sensors.copied()),
    )
}

/** [PanelAppearance.withCustomSensorDuplicated] plus the sensor's refresh rate, in one content change. */
fun ProfileContent.withCustomSensorDuplicated(id: PanelMetric, title: String, copyId: PanelMetric = PanelMetric.newCustom()): ProfileContent =
    copy(
        appearance = appearance.withCustomSensorDuplicated(id, title, copyId),
        sampling = sampling.overrides[id]?.let { sampling.copy(overrides = sampling.overrides + (copyId to it)) } ?: sampling,
    )
