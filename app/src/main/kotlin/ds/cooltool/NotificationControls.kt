package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtCheckboxRow
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.cockpit.component.CtDropdown
import ds.cooltool.cockpit.component.CtListRow
import ds.cooltool.cockpit.component.CtOption
import ds.cooltool.cockpit.component.CtSwitchRow
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.engine.SamplingEditor
import ds.cooltool.metrics.NotificationCount
import ds.cooltool.metrics.NotificationKind
import ds.cooltool.metrics.NotificationSettings
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SamplingSettings

private fun NotificationCount.icon() = when (this) {
    NotificationCount.Notifications -> CockpitIcon.Mail
    NotificationCount.Apps -> CockpitIcon.Apps
}

/** Count, Ongoing, Silent and the Categories dialog of the Notifications sensor. */
@Composable
internal fun NotificationSourceControls(draft: SamplingSettings, editor: SamplingEditor, metric: PanelMetric, enabled: Boolean) {
    if (metric != PanelMetric.Notifications) return
    val settings = draft.notifications
    fun change(next: NotificationSettings) { if (next != settings) editor.change(draft.copy(notifications = next)) }
    CtDropdown(stringResource(R.string.notifications_count), settings.count, NotificationCount.entries.map { CtOption(it, it.label(), it.icon()) },
        { change(settings.copy(count = it)) }, enabled = enabled)
    CtSwitchRow(stringResource(R.string.notifications_ongoing), settings.ongoing, { change(settings.copy(ongoing = it)) }, enabled = enabled)
    CtSwitchRow(stringResource(R.string.notifications_silent), settings.silent, { change(settings.copy(silent = it)) }, enabled = enabled)
    var choosing by rememberSaveable { mutableStateOf(false) }
    val counted = NotificationKind.entries.count { it !in settings.hiddenKinds }
    CtListRow(stringResource(R.string.notifications_categories), { choosing = true }, enabled = enabled, last = true,
        value = when (counted) {
            NotificationKind.entries.size -> stringResource(R.string.value_all)
            0 -> stringResource(R.string.value_none)
            else -> stringResource(R.string.counted_of, counted, NotificationKind.entries.size)
        })
    if (choosing) CtDialog(
        onDismissRequest = { choosing = false }, title = stringResource(R.string.notifications_categories),
        actions = {
            CtButton(stringResource(R.string.action_done), { choosing = false }, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
        },
    ) {
        NotificationKind.entries.forEach { kind ->
            CtCheckboxRow(kind.label(), kind !in settings.hiddenKinds, { counted ->
                change(settings.copy(hiddenKinds = if (counted) settings.hiddenKinds - kind else settings.hiddenKinds + kind))
            }, enabled = enabled)
        }
    }
}
