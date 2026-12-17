package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import ds.cooltool.designsystem.ColorSettingRow
import ds.cooltool.metrics.*
import ds.cooltool.panel.backgroundArgb

@Composable
internal fun PanelBackgroundColorControl(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    ColorSettingRow(stringResource(R.string.panel_background), draft.palette.background,
        draft.copy(palette = draft.palette.copy(background = null)).backgroundArgb(), enabled,
        icon = ds.cooltool.cockpit.icon.CockpitIcon.Panel) {
        change(draft.copy(palette = draft.palette.copy(background = it)))
    }
}
