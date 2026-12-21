package ds.cooltool.designsystem

import androidx.compose.runtime.Composable

/**
 * A per-sensor color: the swatch shows the override or the inherited default; the Reset
 * icon button returns the sensor to the default (set in Sensors › Defaults).
 */
@Composable
fun SensorColorSetting(
    title: String, override: Long?, default: Long, enabled: Boolean,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null, onChange: (Long?) -> Unit,
) {
    ColorSettingRow(title, override, default, enabled, icon = icon, onChange = onChange)
}
