package ds.cooltool.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.R
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.remoteScrollArea

/** A newer release: its changelog, Skip (never offered again automatically) and Update. */
@Composable
internal fun UpdateDialog(state: UpdateState, update: (AppRelease) -> Unit, skip: (AppRelease) -> Unit, dismiss: () -> Unit) {
    val release = when (state) {
        is UpdateState.Available -> state.release
        is UpdateState.Downloading -> state.release
        is UpdateState.Failed -> state.release
        else -> return
    }
    val c = Cockpit.colors
    val type = Cockpit.type
    val downloading = state is UpdateState.Downloading
    CtDialog(
        dismiss, stringResource(R.string.update_title, release.version),
        actions = {
            CtButton(stringResource(R.string.update_skip), { skip(release) }, style = CtButtonStyle.Outline, shape = CtButtonShape.Pill)
            CtButton(stringResource(if (state is UpdateState.Failed) R.string.action_retry else R.string.update_install),
                { update(release) }, enabled = !downloading, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
        },
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 360.dp)
                .remoteScrollArea(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (release.notes.isNotEmpty()) CtText(release.notes, type.secondary, color = c.fg2)
        }
        when (state) {
            is UpdateState.Downloading ->
                CtText(stringResource(R.string.update_downloading, (state.progress * 100).toInt()), type.data, color = c.accent)
            is UpdateState.Failed -> CtText(stringResource(R.string.update_failed), type.secondary, color = c.critical)
            else -> Unit
        }
    }
}
