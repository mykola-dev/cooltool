package ds.cooltool.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.fittedPath
import ds.cooltool.cockpit.icon.fittedSolidPath
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.NoIcon

/** Cockpit glyph for a built-in sensor; null for custom sensors (they keep their text prefix). */
fun PanelMetric.panelIcon(): CockpitIcon? = if (this !in PanelMetric.entries) null else when (this) {
    PanelMetric.BatteryLevel -> CockpitIcon.Battery
    PanelMetric.BatteryTemperature -> CockpitIcon.Temperature
    PanelMetric.BatteryVoltage -> CockpitIcon.Voltage
    PanelMetric.BatteryStatus -> CockpitIcon.Battery
    PanelMetric.BatteryCurrent -> CockpitIcon.Current
    PanelMetric.BatteryPlugged -> CockpitIcon.Plug
    PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal -> CockpitIcon.Memory
    PanelMetric.CpuSystem, PanelMetric.CpuProcess, PanelMetric.CpuHeadroom -> CockpitIcon.Cpu
    PanelMetric.CpuFrequency -> CockpitIcon.Frequency
    PanelMetric.NetworkRx -> CockpitIcon.Download
    PanelMetric.NetworkTx -> CockpitIcon.Upload
    PanelMetric.DataUsage -> CockpitIcon.Database
    PanelMetric.NetworkTransport -> CockpitIcon.Network
    PanelMetric.WifiSignal -> CockpitIcon.Wifi
    PanelMetric.CellSignal -> CockpitIcon.Cellular
    PanelMetric.GnssSatellites -> CockpitIcon.Satellite
    PanelMetric.StorageAvailable, PanelMetric.StorageTotal -> CockpitIcon.Storage
    PanelMetric.Clock -> CockpitIcon.Time
    PanelMetric.AmbientTemperature, PanelMetric.CpuTemperature, PanelMetric.SkinTemperature -> CockpitIcon.Temperature
    PanelMetric.GpuTemperature -> CockpitIcon.Gpu
    PanelMetric.DiskRead, PanelMetric.DiskWrite -> CockpitIcon.Storage
    PanelMetric.Notifications -> CockpitIcon.Mail
    PanelMetric.Audio -> CockpitIcon.Speaker
    else -> CockpitIcon.Gauge
}

/** The sensor's icon: its chosen Cockpit icon, none, or the built-in default ([CockpitIcon.Gauge] for custom). */
fun PanelAppearance.sensorIcon(metric: PanelMetric): CockpitIcon? = when (val key = sensorIcons[metric]) {
    null -> metric.panelIcon() ?: CockpitIcon.Gauge
    NoIcon -> null
    else -> CockpitIcon.entries.firstOrNull { it.name == key } ?: metric.panelIcon()
        ?: CockpitIcon.Gauge
}

/** Icons a sensor may use, in picker order. */
val SensorIconChoices: List<CockpitIcon> = listOf(
    CockpitIcon.Battery, CockpitIcon.Plug, CockpitIcon.Voltage,
    CockpitIcon.Current, CockpitIcon.Temperature, CockpitIcon.Fan, CockpitIcon.Cpu, CockpitIcon.Gpu,
    CockpitIcon.Frequency, CockpitIcon.Memory, CockpitIcon.Storage, CockpitIcon.Network, CockpitIcon.Download,
    CockpitIcon.Upload, CockpitIcon.Wifi, CockpitIcon.Cellular, CockpitIcon.Sim, CockpitIcon.Bluetooth,
    CockpitIcon.Gps, CockpitIcon.Satellite, CockpitIcon.Time, CockpitIcon.Date, CockpitIcon.Brightness,
    CockpitIcon.Gauge, CockpitIcon.Chart, CockpitIcon.Bars, CockpitIcon.Equalizer, CockpitIcon.Display, CockpitIcon.Apps,
    CockpitIcon.Eye, CockpitIcon.Lock, CockpitIcon.Alert, CockpitIcon.Bell, CockpitIcon.Heart, CockpitIcon.Power,
    CockpitIcon.Phone, CockpitIcon.SdCard, CockpitIcon.Database, CockpitIcon.Cloud, CockpitIcon.Home, CockpitIcon.Speaker,
    CockpitIcon.Hourglass, CockpitIcon.Antenna, CockpitIcon.Flame, CockpitIcon.Percent, CockpitIcon.Derived,
    CockpitIcon.Mail, CockpitIcon.Info, CockpitIcon.Code, CockpitIcon.Log,
    CockpitIcon.PowerLine, CockpitIcon.SolarPanel, CockpitIcon.Bulb, CockpitIcon.Droplet, CockpitIcon.Handset, CockpitIcon.Floppy, CockpitIcon.Alien,
)

/** Panel icon stroke: ≈9 % of the box so small panels stay legible. */
fun labelIconStrokePx(box: Float) = (box * .09f).coerceAtLeast(1f)

/** Icon box edge as a fraction of the font size. Spacing around it is template text. */
const val LabelIconEm = 1.05f

/** Horizontal space an icon takes in a label, in px. */
fun labelIconAdvancePx(fontSizePx: Float) = fontSizePx * LabelIconEm

/**
 * A label icon sized from [fontSize]. The stroke scales with the text (≈9 % of the box)
 * so small panels stay legible; [shadow] mirrors the panel's text shadow (offset only).
 */
@Composable
fun LabelIcon(icon: CockpitIcon, color: Color, fontSize: TextUnit, modifier: Modifier = Modifier, shadow: Shadow? = null,
    outlinePx: Float = 0f, outlineColor: Color = Color.Black) {
    LabelIconPx(icon, color, with(LocalDensity.current) { fontSize.toPx() } * LabelIconEm, modifier, shadow, outlinePx,
        outlineColor)
}

/**
 * [LabelIcon] with an explicit box edge in px (gauge captions). The glyph fills the box
 * edge to edge (stroke included) and is centred on its drawn bounds, so every icon lines
 * up with the text centre and the bar centre regardless of its 24-grid padding.
 */
@Composable
fun LabelIconPx(icon: CockpitIcon, color: Color, px: Float, modifier: Modifier = Modifier, shadow: Shadow? = null,
    /** The panel's text outline: a stroke around the glyph, drawn under it. */
    outlinePx: Float = 0f, outlineColor: Color = Color.Black) {
    val density = LocalDensity.current
    val strokePx = labelIconStrokePx(px)
    val path = remember(icon, px) { icon.fittedPath(px, strokePx, fill = true) }
    val solid = remember(icon, px) { icon.fittedSolidPath(px, strokePx, fill = true) }
    Canvas(modifier.size(with(density) { px.toDp() })) {
        val stroke = Stroke(strokePx, cap = StrokeCap.Square, join = StrokeJoin.Miter)
        fun draw(tint: Color) {
            if (icon.filled) drawPath(path, tint) else drawPath(path, tint, style = stroke)
            if (solid != null) drawPath(solid, tint)
        }
        if (shadow != null && shadow.color.alpha > 0f) translate(shadow.offset.x, shadow.offset.y) { draw(shadow.color) }
        if (outlinePx > 0f) drawPath(path, outlineColor, style = Stroke(
            (if (icon.filled) 0f else strokePx) + 2 * outlinePx, join = StrokeJoin.Round))
        draw(color)
    }
}

