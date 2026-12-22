package ds.cooltool.designsystem

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtDivider
import ds.cooltool.cockpit.component.CtHelp
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtSectionHeader
import ds.cooltool.cockpit.component.CtSubheader
import ds.cooltool.cockpit.component.ctSectionBreak
import ds.cooltool.cockpit.icon.CockpitIcon

/** Shared geometry for settings sections and the layout constructor. */
object SettingsGeometry {
    /** Horizontal inset of settings pages (Cockpit gutter). */
    val pagePadding = 16.dp
    val cardGap = 4.dp
    val cardPadding = 4.dp
    val labelHeight = 48.dp
    val gaugeTileWidth = 48.dp
    val columnResizeTouchWidth = 24.dp
}

/**
 * Height of the bottom navigation (including the Power cradle). Page content scrolls
 * underneath it and pads its end by this much so the last item can scroll clear.
 */
val LocalBottomBarInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** Quiet second-level heading for controls inside a section, not a full section row. */
@Composable
fun SettingsSubsectionHeader(title: String, modifier: Modifier = Modifier) = CtSubheader(title, modifier)

@Composable
fun SettingsHint(text: String, modifier: Modifier = Modifier) = CtHelp(text, modifier)

@Composable
fun SettingsSectionHeader(
    title: String, count: Int? = null, center: (@Composable () -> Unit)? = null, action: @Composable RowScope.() -> Unit = {},
) = CtSectionHeader(title, count = count, center = center, action = action)

/** Full-bleed groove divider through the page inset. */
@Composable
fun SettingsSectionDivider() = CtDivider(Modifier.ctSectionBreak(), bleed = SettingsGeometry.pagePadding)

@Composable
fun AddSectionAction(description: String, enabled: Boolean, onClick: () -> Unit) =
    CtIconButton(CockpitIcon.Add, description, onClick, enabled = enabled, accent = true)
