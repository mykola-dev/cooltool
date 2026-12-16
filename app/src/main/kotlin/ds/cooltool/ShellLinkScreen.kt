package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.AccessGate
import ds.cooltool.cockpit.component.*
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.shelllink.ShellLinkPhase
import ds.cooltool.shelllink.ShellLinkState
import ds.cooltool.shelllink.summary

private fun ShellLinkPhase.tone() = if (this == ShellLinkPhase.Running) CtStateTone.Normal else CtStateTone.Stale

/**
 * Shell Link setup and status. Steps the user must do are buttons that open the right system
 * screen; Connect takes ADB port 5555 when it is open, otherwise pairing, after which all is automatic.
 */
@Composable
internal fun ShellLinkScreen(
    state: ShellLinkState,
    canWriteSecureSettings: Boolean,
    notificationsAllowed: Boolean,
    pairingSupported: Boolean,
    openDeveloperOptions: () -> Unit,
    openAboutPhone: () -> Unit,
    connect: () -> Unit,
    cancelPairing: () -> Unit,
    start: () -> Unit,
    stop: () -> Unit,
    forget: () -> Unit,
    setAutostart: (Boolean) -> Unit,
) {
    ds.cooltool.cockpit.component.CtSettingsColumn(
        Modifier.ctFullWidthContent().fillMaxWidth(), verticalPadding = 0.dp, spacing = 12.dp,
    ) {
        val phase = state.phase
        CtStateBox(CockpitIcon.Code, stringResource(phase.summary), tone = phase.tone()) {
            when (phase) {
                ShellLinkPhase.Running -> CtButton(stringResource(R.string.action_stop), stop, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
                ShellLinkPhase.Stopped -> CtButton(stringResource(R.string.action_start), start, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
                ShellLinkPhase.Starting -> CtLoading()
                else -> Unit
            }
        }
        state.error?.let { CtErrorBox(it) }
        CtHelp(stringResource(R.string.shell_link_intro))

        if (phase == ShellLinkPhase.NotPaired || phase == ShellLinkPhase.Pairing) {
            CtDivider(bleed = SettingsGeometry.pagePadding)
            CtSectionHeader(stringResource(R.string.setup_header))
            SetupStep(1, stringResource(R.string.developer_options), if (state.developerOptions) stringResource(R.string.state_on) else
                stringResource(R.string.developer_options_help), state.developerOptions) {
                if (!state.developerOptions) CtButton(stringResource(R.string.action_open), openAboutPhone, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
            }
            // Notifications carry the pairing code field; port 5555 needs none.
            if (pairingSupported) {
                if (notificationsAllowed) SetupStep(2, stringResource(ds.cooltool.access.runtime.R.string.notifications), stringResource(R.string.allowed), true) {}
                else AccessGate(setOf(Access.Notifications))
            }
            SetupStep(if (pairingSupported) 3 else 2, stringResource(R.string.connect), when {
                phase == ShellLinkPhase.Pairing -> stringResource(R.string.pair_help_pairing)
                pairingSupported -> stringResource(R.string.connect_help)
                else -> stringResource(R.string.connect_help_computer)
            }, false) {
                if (phase == ShellLinkPhase.Pairing) {
                    CtButton(stringResource(R.string.action_open), openDeveloperOptions, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
                    CtButton(stringResource(R.string.action_cancel), cancelPairing, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
                } else CtButton(stringResource(R.string.connect), connect, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill,
                    enabled = state.developerOptions)
            }
            if (pairingSupported) CtHelp(stringResource(R.string.pair_after))
            CtSectionHeader(stringResource(R.string.computer_header))
            CtHelp(stringResource(R.string.computer_help))
        }

        CtDivider(bleed = SettingsGeometry.pagePadding)
        CtSectionHeader(stringResource(R.string.options))
        CtSwitchRow(stringResource(R.string.automatic_reconnect), state.autostart, setAutostart,
            subtitle = if (canWriteSecureSettings) stringResource(R.string.automatic_reconnect_help)
                else stringResource(R.string.automatic_reconnect_later))
        if (phase != ShellLinkPhase.NotPaired && phase != ShellLinkPhase.Pairing) {
            CtButton(stringResource(R.string.forget_pairing), forget, style = CtButtonStyle.Critical, shape = CtButtonShape.Pill,
                icon = CockpitIcon.Trash)
        }

    }
}

@Composable
private fun SetupStep(number: Int, title: String, subtitle: String, done: Boolean,
                      trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    CtStateBox(if (done) CockpitIcon.Check else CockpitIcon.Info, stringResource(R.string.setup_step, number, title), subtitle = subtitle,
        tone = if (done) CtStateTone.Normal else CtStateTone.Stale, trailing = trailing)
}
