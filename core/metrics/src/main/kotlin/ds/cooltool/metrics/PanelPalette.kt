package ds.cooltool.metrics

/** Unsigned 32-bit ARGB overrides for one sensor: its color (label, icon and gauge) and its Alert color. */
data class SensorPalette(val text: Long? = null, val alert: Long? = null) {
    init { require(listOfNotNull(text, alert).all { it in 0..0xFFFFFFFFL }) }
}

data class PanelPalette(
    /** Default sensor color (labels, icons and gauges). */
    val text: Long? = null,
    val background: Long? = null,
    val sensors: Map<PanelMetric, SensorPalette> = emptyMap(),
    /** Default Alert color. */
    val alert: Long? = null,
) {
    init {
        require(listOfNotNull(text, background, alert).all { it in 0..0xFFFFFFFFL })
    }
}

/** Built-in defaults; the sensor and Alert colors are members of the default chooser palette. */
const val DefaultSensorArgb = 0xFFE0E0E0L
/** The palette's vivid red (hue 0°, saturation 85%). */
const val DefaultAlertArgb = 0xFFFF2626L
/** Semi-transparent black: the default panel background. */
const val DefaultBackgroundArgb = 0xB3000000L

fun opaqueArgb(rgb: Int): Long = 0xFF000000L or rgb.toLong()

/**
 * When a numeric sensor shows its Alert color: at or below [below], at or above [above]. A null
 * threshold is Off; both may be set. Text sensors never alert.
 */
data class SensorAlert(val below: Double? = null, val above: Double? = null) {
    init { require(below?.isFinite() != false && above?.isFinite() != false) }
    val off: Boolean get() = below == null && above == null
}

/** Battery turns the Alert color at 10% and below out of the box; other sensors start Off. */
fun defaultAlert(metric: PanelMetric): SensorAlert =
    if (metric == PanelMetric.BatteryLevel) SensorAlert(below = 10.0) else SensorAlert()

fun PanelAppearance.alert(metric: PanelMetric): SensorAlert =
    if (metric !in registry || !supportsPlot(metric, registry)) SensorAlert()
    else alerts[metric] ?: defaultAlert(metric)

fun PanelAppearance.withAlert(metric: PanelMetric, alert: SensorAlert): PanelAppearance {
    require(metric in registry)
    return copy(alerts = if (alert == defaultAlert(metric)) alerts - metric else alerts + (metric to alert))
}

/** True while [sample] is at or past either threshold; no reading never alerts. */
fun PanelAppearance.alerting(metric: PanelMetric, sample: MetricSample?): Boolean {
    val alert = alert(metric)
    if (alert.off || sample == null) return false
    val value = sample.plotValue() ?: return false
    return alert.below?.let { value <= it } == true || alert.above?.let { value >= it } == true
}

/**
 * An alert at zero on a scale through zero fills the gauge from zero (by magnitude),
 * so it reads as a signed magnitude; every other gauge fills from the scale's minimum.
 * 0 dBFS is a loudness, not a zero, so Audio always fills from the minimum.
 */
fun PanelAppearance.fillsFromZero(metric: PanelMetric, range: PlotRange): Boolean =
    metric != PanelMetric.Audio && range.minimum < 0 && range.maximum > 0 && alert(metric).let { it.below == 0.0 || it.above == 0.0 }

/** The sensor's single static color; never null so labels, icons and gauges always agree. */
fun PanelAppearance.staticArgb(metric: PanelMetric): Long =
    sensorColorOverride(metric, SensorColorChannel.Color) ?: palette.text ?: DefaultSensorArgb

/** The panel's default Alert color. */
fun PanelPalette.alertArgb(): Long = alert ?: DefaultAlertArgb

fun PanelAppearance.alertArgb(metric: PanelMetric): Long =
    sensorColorOverride(metric, SensorColorChannel.Alert) ?: palette.alertArgb()

/** The color of every element of a sensor (label text, icon, gauge) for [sample]. */
fun PanelAppearance.sensorArgb(metric: PanelMetric, sample: MetricSample? = null): Long =
    if (alerting(metric, sample)) alertArgb(metric) else staticArgb(metric)

enum class SensorColorChannel { Color, Alert }

/** Explicit per-sensor override; null = inherits the default. */
fun PanelAppearance.sensorColorOverride(metric: PanelMetric, channel: SensorColorChannel): Long? {
    val colors = palette.sensors[metric]
    return when (channel) {
        SensorColorChannel.Color -> colors?.text
        SensorColorChannel.Alert -> colors?.alert
    }
}

/** Null removes the override rather than copying a default. */
fun PanelAppearance.withSensorColor(metric: PanelMetric, channel: SensorColorChannel, argb: Long?): PanelAppearance {
    val colors = palette.sensors[metric] ?: SensorPalette()
    return withSensorPalette(metric, when (channel) {
        SensorColorChannel.Color -> colors.copy(text = argb)
        SensorColorChannel.Alert -> colors.copy(alert = argb)
    })
}

/** Editing/removing one override never changes a different sensor or panel defaults. */
fun PanelAppearance.withSensorPalette(metric: PanelMetric, colors: SensorPalette): PanelAppearance {
    require(metric in registry)
    val updated = if (colors == SensorPalette()) palette.sensors - metric else palette.sensors + (metric to colors)
    return copy(palette = palette.copy(sensors = updated))
}

/** Choose once, not on render/restart. A missing palette never invents a reference. */
fun PanelAppearance.withInitialSensorColor(metric: PanelMetric, color: Long?): PanelAppearance {
    if (color == null || sensorColorOverride(metric, SensorColorChannel.Color) != null) return this
    return withSensorColor(metric, SensorColorChannel.Color, color)
}

fun parseArgb(text: String): Long? {
    val hex = text.removePrefix("#")
    if (hex.length !in listOf(6, 8) || hex.any { it !in "0123456789abcdefABCDEF" }) return null
    return hex.toLongOrNull(16)?.let { if (hex.length == 6) 0xFF000000L or it else it }
}

fun formatArgb(argb: Long): String {
    require(argb in 0..0xFFFFFFFFL)
    return "#" + argb.toString(16).uppercase().padStart(8, '0')
}

/** Pure HSV conversion shared by the wheel, exact entry and JVM checks. */
data class HsvColor(val hue: Float, val saturation: Float, val value: Float, val alpha: Float = 1f) {
    init {
        require(hue.isFinite() && hue in 0f..360f)
        require(listOf(saturation, value, alpha).all { it.isFinite() && it in 0f..1f })
    }
    fun argb(): Long {
        val chroma = value * saturation
        val h = (hue % 360) / 60
        val x = chroma * (1 - kotlin.math.abs(h % 2 - 1))
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(chroma, x, 0f); 1 -> Triple(x, chroma, 0f)
            2 -> Triple(0f, chroma, x); 3 -> Triple(0f, x, chroma)
            4 -> Triple(x, 0f, chroma); else -> Triple(chroma, 0f, x)
        }
        fun byte(v: Float) = kotlin.math.round(v * 255).toLong().coerceIn(0, 255)
        val m = value - chroma
        return (byte(alpha) shl 24) or (byte(r + m) shl 16) or (byte(g + m) shl 8) or byte(b + m)
    }
    companion object {
        fun from(argb: Long): HsvColor {
            require(argb in 0..0xFFFFFFFFL)
            val r = ((argb shr 16) and 255) / 255f
            val g = ((argb shr 8) and 255) / 255f
            val b = (argb and 255) / 255f
            val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
            val hue = when {
                d == 0f -> 0f
                max == r -> 60 * ((g - b) / d % 6)
                max == g -> 60 * ((b - r) / d + 2)
                else -> 60 * ((r - g) / d + 4)
            }
            return HsvColor((hue + 360) % 360, if (max == 0f) 0f else d / max, max,
                ((argb shr 24) and 255) / 255f)
        }
    }
}
