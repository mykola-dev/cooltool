package ds.cooltool

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.AccessList
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtDivider
import ds.cooltool.cockpit.component.CtErrorBox
import ds.cooltool.cockpit.component.CtSectionHeader
import ds.cooltool.cockpit.component.CtSettingsColumn
import ds.cooltool.cockpit.component.CtStateBox
import ds.cooltool.cockpit.component.CtSwitchRow
import ds.cooltool.cockpit.component.CtTabs
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.designsystem.LocalBottomBarInset
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.shelllink.ShellLinkPhase
import ds.cooltool.shelllink.ShellLinkState
import ds.cooltool.shelllink.summary
import kotlinx.coroutines.launch

/** Device tricks and Android permissions have separate, independently scrolling pages. */
@Composable
internal fun AdvancedScreen(
    overlayAllowed: Boolean,
    gnssActive: Boolean,
    stopGnss: () -> Unit,
    runOnStartup: Boolean,
    setRunOnStartup: (Boolean) -> Unit,
    listenerAllowed: Boolean,
    autoDismiss: Boolean,
    setAutoDismiss: (Boolean) -> Unit,
    shellLink: ShellLinkState,
    openShellLink: () -> Unit,
    homeAssistantConfigured: Boolean,
    openHomeAssistant: () -> Unit,
    setHideStatusBar: (Boolean) -> Unit,
    /** Null in builds without self-update. */
    checkForUpdates: Boolean? = null,
    setCheckForUpdates: (Boolean) -> Unit = {},
) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        CtTabs(listOf(stringResource(R.string.tab_tricks), stringResource(R.string.tab_permissions)), pager.currentPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            modifier = Modifier.cockpitTabBar(),
            inkPosition = { pager.currentPage + pager.currentPageOffsetFraction })
        HorizontalPager(pager, modifier = Modifier.weight(1f)) { page ->
            CtSettingsColumn(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomBarInset.current),
                spacing = 12.dp, obscuredBottom = LocalBottomBarInset.current,
            ) {
                if (page == 0) {
                    CtStateBox(CockpitIcon.Code, stringResource(R.string.title_shell_link), subtitle = stringResource(shellLink.phase.summary), onClick = openShellLink)
                    CtStateBox(CockpitIcon.Home, "Home Assistant", subtitle = if (homeAssistantConfigured) stringResource(R.string.set_up) else stringResource(R.string.not_set_up),
                        onClick = openHomeAssistant)
                    CtDivider(bleed = SettingsGeometry.pagePadding)
                    CtSectionHeader(stringResource(R.string.system_ui))
                    CtSwitchRow(stringResource(R.string.hide_status_bar), shellLink.hideStatusBar, setHideStatusBar,
                        enabled = !shellLink.statusBarBusy && (shellLink.phase == ShellLinkPhase.Running || shellLink.hideStatusBar),
                        subtitle = when {
                            shellLink.statusBarBusy -> stringResource(R.string.updating)
                            shellLink.phase == ShellLinkPhase.Unsupported -> stringResource(shellLink.phase.summary)
                            shellLink.phase != ShellLinkPhase.Running -> stringResource(R.string.needs)
                            else -> null
                        },
                        badge = stringResource(R.string.title_shell_link).takeIf {
                            !shellLink.statusBarBusy && shellLink.phase != ShellLinkPhase.Running && shellLink.phase != ShellLinkPhase.Unsupported
                        })
                    shellLink.statusBarError?.let { error ->
                        CtErrorBox(error, stringResource(R.string.action_retry), { setHideStatusBar(shellLink.hideStatusBar) },
                            actionEnabled = shellLink.phase == ShellLinkPhase.Running && !shellLink.statusBarBusy)
                    }
                    // Hides Android's overlay notice and the panel's notification by snoozing them.
                    CtSwitchRow(stringResource(R.string.hide_cooltool_notifications), autoDismiss, setAutoDismiss,
                        subtitle = if (!listenerAllowed) stringResource(R.string.needs_notification_access) else null)
                    CtDivider(bleed = SettingsGeometry.pagePadding)
                    CtSectionHeader(stringResource(R.string.startup))
                    CtSwitchRow(stringResource(R.string.run_on_startup), runOnStartup, setRunOnStartup,
                        subtitle = if (runOnStartup && !overlayAllowed) stringResource(R.string.needs_overlay) else null)
                    if (checkForUpdates != null) {
                        CtDivider(bleed = SettingsGeometry.pagePadding)
                        CtSectionHeader(stringResource(R.string.updates))
                        CtSwitchRow(stringResource(R.string.check_for_updates), checkForUpdates, setCheckForUpdates)
                    }
                } else {
                    AccessList(LocalContext.current, excluded = setOf(Access.ShellLink))
                    if (gnssActive) {
                        CtDivider(bleed = SettingsGeometry.pagePadding)
                        CtSectionHeader(stringResource(R.string.active_gnss))
                        CtStateBox(CockpitIcon.Satellite, stringResource(R.string.active_gnss_running),
                            subtitle = stringResource(R.string.active_gnss_help)) {
                            CtButton(stringResource(R.string.action_stop), stopGnss, style = CtButtonStyle.Critical, shape = CtButtonShape.Pill)
                        }
                    }
                }
            }
        }
    }
}
