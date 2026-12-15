package ds.cooltool

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ds.cooltool.engine.AppearanceEditState
import ds.cooltool.engine.AppearanceEditor
import ds.cooltool.engine.AppearanceError
import ds.cooltool.metrics.PanelSnapshot

@Composable
internal fun AppearanceScreen(
    state: AppearanceEditState, editor: AppearanceEditor, snapshot: State<PanelSnapshot>,
    page: PanelPage = PanelPage.Layout,
) {
    val draft = state.draft ?: return
    val enabled = (editor.liveSave || !state.saving) && state.error != AppearanceError.Conflict
    if (page == PanelPage.Layout) {
        PanelLayoutEditor(draft, snapshot, enabled, editor::change)
    }
    if (page == PanelPage.Chart) {
        PanelChartControls(draft, enabled, editor::change)
    }
    if (page == PanelPage.Style) {
        PanelStyleControls(draft, enabled, editor::change)
    }
    if (state.error == AppearanceError.Save) {
        ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.edits_not_saved), stringResource(R.string.action_retry), editor::apply, actionEnabled = !state.saving)
    }
    if (state.error == AppearanceError.Conflict) {
        ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.profile_changed_elsewhere), stringResource(R.string.action_reload_profile), editor::reloadSaved)
    }
    if (!editor.liveSave) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ds.cooltool.cockpit.component.CtButton(stringResource(if (state.saving) R.string.action_saving else R.string.action_apply),
            editor::apply, enabled = enabled, style = ds.cooltool.cockpit.component.CtButtonStyle.Accent,
            shape = ds.cooltool.cockpit.component.CtButtonShape.Pill)
        ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_cancel), editor::cancel, enabled = enabled,
            style = ds.cooltool.cockpit.component.CtButtonStyle.Borderless, shape = ds.cooltool.cockpit.component.CtButtonShape.Pill)
    }
}

@Composable
internal fun AppearanceToggle(description: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) =
    ds.cooltool.cockpit.component.CtSwitchRow(description, checked, onChange, enabled = enabled)
