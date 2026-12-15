package ds.cooltool.designsystem

import androidx.compose.ui.res.stringResource
import ds.cooltool.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ds.cooltool.SettingsToolbar

/** Full-window transactional editor using the same shell as nested settings. */
@Composable
internal fun SettingsEditorWindow(
    title: String, canApply: Boolean, dismiss: () -> Unit, apply: () -> Unit,
    /** Extra toolbar actions shown before Save, such as an icon-only reset. */
    actions: @Composable RowScope.() -> Unit = {},
    /** Shown before the title, such as the edited color. */
    leading: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding().then(
                if (ds.cooltool.cockpit.theme.isTelevision) Modifier.padding(horizontal = 40.dp, vertical = 16.dp)
                else Modifier),
            containerColor = ds.cooltool.cockpit.theme.Cockpit.colors.bg,
            topBar = { SettingsToolbar(title, enabled = true, back = dismiss, header = leading?.let { lead -> {
                lead()
                ds.cooltool.cockpit.text.CtText(title, ds.cooltool.cockpit.theme.Cockpit.type.title,
                    Modifier.weight(1f).padding(start = 8.dp), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            } }) {
                actions()
                ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_save), apply, enabled = canApply,
                    style = ds.cooltool.cockpit.component.CtButtonStyle.Borderless,
                    shape = ds.cooltool.cockpit.component.CtButtonShape.Pill)
            } },
            content = content,
        )
    }
}
