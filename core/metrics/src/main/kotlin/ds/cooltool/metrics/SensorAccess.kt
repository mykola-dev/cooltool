package ds.cooltool.metrics

import ds.cooltool.access.Access

/** Sensors that only work through Shell Link, whatever their settings. */
private val shellLinkMetrics = setOf(
    PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature,
    PanelMetric.DiskRead, PanelMetric.DiskWrite,
)

/**
 * What a sensor needs the user to allow with its current [sampling] choices. The one place that
 * says so: the sensor page's gate, the switch that asks for access and the methods that need more
 * all read it, and the sources report the same [Access] on their samples.
 */
fun accessRequirements(
    metric: PanelMetric, sampling: SamplingSettings, registry: SensorRegistry = SensorRegistry.BuiltIn,
): Set<Access> = when {
    metric == PanelMetric.Audio -> setOf(Access.Microphone, Access.Overlay)
    metric in shellLinkMetrics -> setOf(Access.ShellLink)
    metric == PanelMetric.CpuSystem -> if (sampling.cpuMethod.shellLink) setOf(Access.ShellLink) else emptySet()
    metric == PanelMetric.GnssSatellites -> setOf(Access.PreciseLocation)
    metric == PanelMetric.CellSignal -> setOf(Access.PhoneState)
    metric == PanelMetric.DataUsage -> setOf(Access.UsageAccess)
    metric == PanelMetric.Notifications -> setOf(Access.NotificationListener)
    // A custom Process source runs a program through Shell Link; a derived one needs what its source needs.
    metric.isCustom -> registry.customSensor(metric)?.recipe.let { recipe ->
        when {
            recipe?.sourceKind == CustomSourceKind.Process -> setOf(Access.ShellLink)
            recipe?.source != null -> accessRequirements(recipe.source, sampling, registry)
            else -> emptySet()
        }
    }
    else -> emptySet()
}
