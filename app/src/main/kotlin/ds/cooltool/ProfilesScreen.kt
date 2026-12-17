package ds.cooltool

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.ctFullWidthContent
import ds.cooltool.cockpit.component.LocalRowContentPadding
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.cockpit.component.CtDivider
import ds.cooltool.cockpit.component.CtErrorBox
import ds.cooltool.cockpit.component.CtHelp
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtLoading
import ds.cooltool.cockpit.component.CtMenu
import ds.cooltool.cockpit.component.CtMenuItem
import ds.cooltool.cockpit.component.CtSectionHeader
import ds.cooltool.cockpit.component.CtStateBox
import ds.cooltool.cockpit.component.CtStateTone
import ds.cooltool.cockpit.component.CtTextField
import ds.cooltool.cockpit.component.CtToastState
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.engine.ProfilesController
import ds.cooltool.engine.ProfilesState
import ds.cooltool.metrics.PanelProfile

private const val NameLimit = 80

/**
 * Profiles (mockup `profilesScreen`, D13): stringResource(R.string.new_profile) field + Add, a radio list with
 * a per-row ⋮ menu (Rename, Clone, Export, Delete), Import as the list action,
 * confirm dialogs, and a toast with Use for imports; switching is silent. No sparklines.
 */
@Composable
internal fun ProfilesScreen(
    state: ProfilesState,
    controller: ProfilesController,
    importDocument: () -> Unit,
    exportProfile: (String) -> Unit,
    toasts: CtToastState,
) {
    val saved = state.saved
    val messageText = state.message?.let { stringResource(it.res) }
    LaunchedEffect(state.message) { messageText?.let { toasts.show(it) } }
    val importedName = state.importedId?.let { id -> state.saved?.profiles?.firstOrNull { it.id == id }?.name }
    val importedText = importedName?.let { stringResource(R.string.profile_imported_named, it) }
    val use = stringResource(R.string.action_use)
    LaunchedEffect(state.importedId) {
        val id = state.importedId ?: return@LaunchedEffect
        val text = importedText ?: return@LaunchedEffect
        if (id != state.saved?.activeId) {
            toasts.show(text, CockpitIcon.Profiles, use) { controller.select(id) }
        }
    }
    if (saved == null) {
        if (state.error != null || !state.busy) CtErrorBox(stringResource(R.string.profiles_not_loaded), stringResource(R.string.action_retry), controller::load, actionEnabled = !state.busy)
        else CtLoading()
        return
    }
    val enabled = !rememberShownBusy(state.busy)
    state.preview?.let { preview ->
        ImportPreview(preview, enabled, controller)
        return
    }

    var name by rememberSaveable { mutableStateOf("") }
    val trimmed = name.trim()
    val duplicate = saved.profiles.any { it.name.equals(trimmed, ignoreCase = true) }
    val savedText = stringResource(R.string.profile_saved_named)
    val create = {
        if (trimmed.isNotEmpty() && !duplicate && !state.busy) {
            controller.create(trimmed)
            toasts.show(savedText.format(trimmed), CockpitIcon.Profiles)
            name = ""
        }
    }
    CtSectionHeader(stringResource(R.string.new_profile))
    // The field box is one body line plus 16 dp above and below (at least 56 dp), so it grows
    // with the font scale; the button beside it (centered on it) matches that height.
    val boxHeight = maxOf(56.dp, with(androidx.compose.ui.platform.LocalDensity.current) {
        ds.cooltool.cockpit.theme.Cockpit.type.body.style.lineHeight.toDp() } + 32.dp)
    CtTextField(
        name, { if (it.length <= NameLimit) name = it }, stringResource(R.string.profile_name),
        enabled = enabled, placeholder = stringResource(R.string.profile_name_example),
        error = if (duplicate) stringResource(R.string.profile_name_taken, trimmed) else null,
        trailing = {
            Spacer(Modifier.width(4.dp))
            CtButton(stringResource(R.string.action_add), create, enabled = enabled && trimmed.isNotEmpty() && !duplicate,
                icon = CockpitIcon.Add, height = boxHeight)
        },
    )
    CtDivider(bleed = SettingsGeometry.pagePadding)
    CtSectionHeader(stringResource(R.string.tab_profiles), count = saved.profiles.size) {
        CtButton(stringResource(R.string.action_import), importDocument, enabled = enabled, style = CtButtonStyle.Borderless,
            shape = CtButtonShape.Pill, icon = CockpitIcon.Download)
    }
    // Long press lifts a row; dragging it over half of a neighbor swaps their places.
    val byId = remember(saved.profiles) { saved.profiles.associateBy { it.id } }
    val ids = remember(saved.profiles) { saved.profiles.map { it.id } }
    val names = remember(saved.profiles) { saved.profiles.map { it.name } }
    ReorderableColumn(
        ids, enabled, state.busy, controller::move,
        Modifier.ctFullWidthContent().fillMaxWidth().selectableGroup(),
    ) { id, _, last, rowModifier, lifted ->
        val profile = byId.getValue(id)
        ProfileRow(
            profile, active = profile.id == saved.activeId, last = last,
            enabled = enabled,
            names = names,
            select = {
                if (profile.id != saved.activeId) controller.select(profile.id)
            },
            controller = controller, exportProfile = exportProfile,
            modifier = rowModifier, lifted = lifted,
        )
    }
}

@Composable
private fun PanelProfile.summary(): String {
    val appearance = content.appearance
    return pluralStringResource(R.plurals.count_labels, appearance.visibleMetrics.size, appearance.visibleMetrics.size) + " · " +
        pluralStringResource(R.plurals.count_gauges, appearance.gauges.size, appearance.gauges.size)
}

@Composable
private fun ProfileRow(
    profile: PanelProfile, active: Boolean, last: Boolean, enabled: Boolean,
    names: List<String>,
    select: () -> Unit, controller: ProfilesController, exportProfile: (String) -> Unit,
    modifier: Modifier = Modifier, lifted: Boolean = false,
) {
    val c = Cockpit.colors
    var menu by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    // The active profile is marked like a dropdown's selected option: a tinted row with an accent rule.
    Row(
        modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.listRow)
            .background(if (active) c.accentSoft else Color.Transparent)
            .drawWithContent {
            drawContent()
            if (active) drawRect(c.accent, size = Size(4.dp.toPx(), size.height))
            if (!last && !lifted) drawRect(c.line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        }.selectable(active, enabled = enabled, role = Role.RadioButton, onClick = select)
            .padding(horizontal = LocalRowContentPadding.current),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = Cockpit.sizes.listRow)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CtText(profile.name, Cockpit.type.body, color = if (active) c.accent else c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                CtText(if (active) stringResource(R.string.profile_active_summary, profile.summary()) else profile.summary(), Cockpit.type.secondary,
                    color = if (active) c.accent else c.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            CtIconButton(CockpitIcon.More, stringResource(R.string.profile_actions_named, profile.name), { menu = true }, enabled = enabled)
            CtMenu(menu, { menu = false }) {
                CtMenuItem(stringResource(R.string.action_rename), { menu = false; renaming = true }, CockpitIcon.Edit)
                CtMenuItem(stringResource(R.string.action_clone), {
                    menu = false
                    controller.duplicate(profile.id, uniqueCopyName(profile.name, names))
                }, CockpitIcon.Copy)
                CtMenuItem(stringResource(R.string.action_export), { menu = false; exportProfile(profile.id) }, CockpitIcon.Export)
                CtMenuItem(stringResource(R.string.action_delete), { menu = false; deleting = true }, CockpitIcon.Trash,
                    enabled = names.size > 1, critical = true)
            }
        }
    }
    if (renaming) RenameDialog(profile, names, { renaming = false }) { controller.rename(profile.id, it) }
    if (deleting) DeleteDialog(profile, { deleting = false }) { controller.delete(profile.id) }
}

/** "Name2", "Name3", …; custom sensors can supply their existing localized copy label. */
internal fun uniqueCopyName(name: String, existing: List<String>, copy: String? = null): String {
    if (copy == null) return ds.cooltool.metrics.nextProfileName(name, existing)
    val taken = existing.map { it.lowercase() }.toSet()
    var n = 1
    while (true) {
        val suffix = if (n == 1) " $copy" else " $copy $n"
        val candidate = name.take(NameLimit - suffix.length).trimEnd() + suffix
        if (candidate.lowercase() !in taken) return candidate
        n++
    }
}

@Composable
private fun RenameDialog(profile: PanelProfile, names: List<String>, dismiss: () -> Unit, rename: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(profile.name) }
    val trimmed = value.trim()
    val clash = trimmed != profile.name && names.any { it.equals(trimmed, ignoreCase = true) && it != profile.name }
    val valid = trimmed.isNotEmpty() && trimmed != profile.name && !clash
    CtDialog(dismiss, stringResource(R.string.rename_profile), actions = {
        CtButton(stringResource(R.string.action_cancel), dismiss, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
        CtButton(stringResource(R.string.action_rename), { rename(trimmed); dismiss() }, enabled = valid, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
    }) {
        CtTextField(value, { if (it.length <= NameLimit) value = it }, stringResource(R.string.profile_name),
            error = if (clash) stringResource(R.string.profile_name_taken, trimmed) else null)
    }
}

@Composable
private fun DeleteDialog(
    profile: PanelProfile,
    dismiss: () -> Unit, delete: () -> Unit,
) {
    CtDialog(dismiss, stringResource(R.string.delete_profile), actions = {
        CtButton(stringResource(R.string.action_cancel), dismiss, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
        CtButton(stringResource(R.string.action_delete), { delete(); dismiss() },
            style = CtButtonStyle.Critical, shape = CtButtonShape.Pill,
            icon = CockpitIcon.Trash)
    }) {
        CtText(stringResource(R.string.delete_profile_body, profile.name),
            Cockpit.type.body, color = Cockpit.colors.fg2)
    }
}

@Composable
private fun ImportPreview(preview: ds.cooltool.metrics.ProfileCodec.Import, enabled: Boolean, controller: ProfilesController) {
    val appearance = preview.content.appearance
    CtSectionHeader(stringResource(R.string.import_preview))
    CtStateBox(CockpitIcon.Profiles, preview.name,
        subtitle = stringResource(R.string.import_preview_summary,
            pluralStringResource(R.plurals.count_labels, appearance.visibleMetrics.size, appearance.visibleMetrics.size),
            pluralStringResource(R.plurals.count_gauges, appearance.gauges.size, appearance.gauges.size),
            chartTitles(appearance).joinToString(", ").ifEmpty { stringResource(R.string.value_none) }))
    if (appearance.registry.customSensors.isNotEmpty()) {
        CtStateBox(CockpitIcon.Lock, pluralStringResource(R.plurals.count_custom_sensors, appearance.registry.customSensors.size, appearance.registry.customSensors.size),
            subtitle = stringResource(R.string.import_custom_help),
            tone = CtStateTone.Stale)
    }
    CtHelp(stringResource(R.string.import_help))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CtButton(stringResource(R.string.import_copy), { controller.confirmImport() }, enabled = enabled, style = CtButtonStyle.Accent,
            shape = CtButtonShape.Pill, icon = CockpitIcon.Download)
        CtButton(stringResource(R.string.action_cancel), controller::cancelImport, enabled = enabled, style = CtButtonStyle.Borderless,
            shape = CtButtonShape.Pill)
    }
}

/** Profiles › Profiles and Profiles › Backup, side by side like the other tabbed sections. */
@Composable
internal fun ProfilesPages(
    page: Int,
    pageShown: (Int) -> Unit,
    enabled: Boolean,
    profilesScrollState: androidx.compose.foundation.ScrollState,
    profiles: @Composable () -> Unit,
    backup: @Composable () -> Unit,
) {
    val pager = androidx.compose.foundation.pager.rememberPagerState(page) { 2 }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { pageShown(pager.currentPage) }
    Column(Modifier.fillMaxSize()) {
        ds.cooltool.cockpit.component.CtTabs(
            listOf(stringResource(R.string.tab_profiles), stringResource(R.string.tab_backup)), pager.currentPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            modifier = Modifier.cockpitTabBar(), enabled = enabled,
            inkPosition = { pager.currentPage + pager.currentPageOffsetFraction })
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f), userScrollEnabled = enabled) { index ->
            val scroll = if (index == 0) profilesScrollState else rememberScrollState()
            ProvideReorderAutoScroll(scroll) { viewport ->
                ds.cooltool.cockpit.component.CtSettingsColumn(
                    Modifier.fillMaxSize().then(viewport).verticalScroll(scroll)
                        .padding(bottom = ds.cooltool.designsystem.LocalBottomBarInset.current),
                    spacing = 12.dp, obscuredBottom = ds.cooltool.designsystem.LocalBottomBarInset.current,
                ) { if (index == 0) profiles() else backup() }
            }
        }
    }
}

/** Profiles › Backup: one file with every profile, the custom sensors and the app settings. */
@Composable
internal fun BackupScreen(
    saved: ds.cooltool.metrics.ProfileCollection,
    state: ds.cooltool.engine.BackupState,
    backUp: () -> Unit,
    restore: () -> Unit,
    toasts: CtToastState,
) {
    val messageText = state.message?.let { stringResource(it.res) }
    LaunchedEffect(state.message) { messageText?.let { toasts.show(it, CockpitIcon.Cloud) } }
    val customSensors = saved.active.content.appearance.registry.customSensors.size
    CtSectionHeader(stringResource(R.string.tab_backup))
    CtStateBox(CockpitIcon.Database,
        pluralStringResource(R.plurals.count_profiles, saved.profiles.size, saved.profiles.size),
        subtitle = pluralStringResource(R.plurals.count_custom_sensors, customSensors, customSensors),
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CtButton(stringResource(R.string.action_back_up), backUp, enabled = !state.busy, style = CtButtonStyle.Accent,
                    shape = CtButtonShape.Pill, icon = CockpitIcon.Upload)
                CtButton(stringResource(R.string.action_restore), restore, enabled = !state.busy, style = CtButtonStyle.Borderless,
                    shape = CtButtonShape.Pill, icon = CockpitIcon.Download)
            }
        })
}

/** What a backup holds before Restore replaces everything with it. */
@Composable
internal fun RestorePreview(backup: ds.cooltool.metrics.Backup, enabled: Boolean, controller: ds.cooltool.engine.BackupController) {
    CtStateBox(CockpitIcon.Profiles,
        pluralStringResource(R.plurals.count_profiles, backup.profiles.size, backup.profiles.size),
        subtitle = backup.profiles.joinToString(", ") { it.name })
    if (backup.customSensorCount > 0) {
        CtStateBox(CockpitIcon.Database,
            pluralStringResource(R.plurals.count_custom_sensors, backup.customSensorCount, backup.customSensorCount))
    }
    CtStateBox(CockpitIcon.Alert, stringResource(R.string.restore_replaces), tone = CtStateTone.Stale)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CtButton(stringResource(R.string.action_restore), controller::confirmRestore, enabled = enabled, style = CtButtonStyle.Critical,
            shape = CtButtonShape.Pill, icon = CockpitIcon.Download)
        CtButton(stringResource(R.string.action_cancel), controller::cancelRestore, enabled = enabled, style = CtButtonStyle.Borderless,
            shape = CtButtonShape.Pill)
    }
}

/** The chart lanes' sources, left to right. */
@Composable
internal fun chartTitles(appearance: ds.cooltool.metrics.PanelAppearance): List<String> {
    val words = ds.cooltool.panel.readingWords()
    val equalizer = stringResource(R.string.chart_equalizer)
    return appearance.charts.map { lane -> lane.metric?.let { words.title(it, appearance.registry) } ?: equalizer }
}
