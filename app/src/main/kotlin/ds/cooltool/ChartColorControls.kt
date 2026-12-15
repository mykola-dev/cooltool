package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import ds.cooltool.designsystem.ColorSettingRow
import ds.cooltool.metrics.*
import ds.cooltool.panel.backgroundArgb

@Composable
internal fun ChartColorControls(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val fallback = (0x66000000L or (if (draft.equalizer) DEFAULT_EQUALIZER_COLOR else defaultGaugeColor(draft.chart ?: PanelMetric.BatteryLevel)).toLong())
    ColorSettingRow(stringResource(R.string.chart_color), draft.palette.chart, fallback, enabled, icon = ds.cooltool.cockpit.icon.CockpitIcon.Chart) {
        change(draft.copy(palette = draft.palette.copy(chart = it)))
    }
}

@Composable
internal fun PanelBackgroundColorControl(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    ColorSettingRow(stringResource(R.string.panel_background), draft.palette.background,
        draft.copy(palette = draft.palette.copy(background = null)).backgroundArgb(), enabled,
        icon = ds.cooltool.cockpit.icon.CockpitIcon.Panel) {
        change(draft.copy(palette = draft.palette.copy(background = it)))
    }
}
