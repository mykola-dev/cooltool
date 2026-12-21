package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import ds.cooltool.designsystem.*
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.LocalAccess
import ds.cooltool.cockpit.component.CtChip
import ds.cooltool.cockpit.component.ctFullWidthContent
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.engine.AppearanceEditState
import ds.cooltool.engine.AppearanceEditor
import ds.cooltool.engine.AppearanceError
import ds.cooltool.engine.SamplingEditState
import ds.cooltool.engine.SamplingEditor
import ds.cooltool.metrics.*
import ds.cooltool.panel.formatReading
import ds.cooltool.panel.sensorIcon
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal enum class SensorsPage(@androidx.annotation.StringRes val title: Int) { Sensors(R.string.tab_sensors), Defaults(R.string.page_defaults) }

/** Global defaults and the catalog have separate pages; per-sensor values are never bulk-replaced. */
@Composable
internal fun SensorsSettingsScreen(
    appearance: AppearanceEditState, editor: AppearanceEditor,
    sampling: SamplingEditState, samplingEditor: SamplingEditor,
    enabled: Boolean, openSensor: (PanelMetric) -> Unit,
    catalog: Flow<PanelSnapshot>,
    addCustom: () -> Unit,
    deleteCustom: (PanelMetric) -> Unit,
    duplicateCustom: (PanelMetric) -> Unit,
    /** The user's predefined-sensor order (storage keys), shared by every profile; [arrangeBuiltIn] stores a new one. */
    builtInOrder: List<String>,
    arrangeBuiltIn: (List<String>) -> Unit,
    /** A page another screen asked for (a sensor page's link to Defaults); [pageShown] consumes it. */
    requestedPage: SensorsPage? = null,
    pageShown: () -> Unit = {},
) {
    val pager = rememberPagerState { SensorsPage.entries.size }
    LaunchedEffect(requestedPage) {
        requestedPage?.let { pager.scrollToPage(it.ordinal); pageShown() }
    }
    val visibleCatalog = remember(catalog, pager.currentPage) {
        if (pager.currentPage == SensorsPage.Sensors.ordinal) catalog else flowOf(PanelSnapshot())
    }
    val snapshot = visibleCatalog.collectAsStateWithLifecycle(PanelSnapshot())
    val scope = rememberCoroutineScope()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(appearance.draft == null, appearance.saved, lifecycle) {
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED) && appearance.draft == null && appearance.saved != null) {
            editor.begin()
        }
    }
    LaunchedEffect(sampling.draft == null, sampling.saved, lifecycle) {
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED) && sampling.draft == null && sampling.saved != null)
            samplingEditor.begin()
    }
    val draft = appearance.draft ?: appearance.saved
    val registry = draft?.registry
    val listed = remember(registry) { registry?.catalogSensors().orEmpty() }
    val shellGranted = LocalAccess.current?.state(Access.ShellLink)?.granted == true
    val missingShellLink = remember(registry, sampling.saved, shellGranted) {
        if (registry == null || shellGranted) emptySet() else {
            val settings = sampling.saved ?: SamplingSettings()
            listed.filterTo(mutableSetOf()) { Access.ShellLink in accessRequirements(it, settings, registry) }
        }
    }
    val eligible = remember(listed, draft?.disabledMetrics, missingShellLink) {
        listed.filter { draft != null && it !in draft.disabledMetrics && it !in missingShellLink }
    }
    val waiting by remember(snapshot, eligible) {
        derivedStateOf(structuralEqualityPolicy()) { snapshot.value.hasWaitingRow(eligible) }
    }
    val editable = enabled && appearance.draft != null && appearance.error != AppearanceError.Conflict
    val canNavigate = enabled && !appearance.saving && !sampling.saving &&
        appearance.draft?.let { it == appearance.saved } != false && appearance.error == null &&
        sampling.draft?.let { it == sampling.saved } != false && sampling.error == null
    ds.cooltool.cockpit.component.CtReadoutLoadingGroup(
        active = pager.currentPage == SensorsPage.Sensors.ordinal && waiting,
    ) {
    Column(Modifier.fillMaxSize()) {
        ds.cooltool.cockpit.component.CtTabs(
            SensorsPage.entries.map { stringResource(it.title) }, pager.currentPage,
            onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
            modifier = Modifier.cockpitTabBar(),
            enabled = enabled,
            inkPosition = { pager.currentPage + pager.currentPageOffsetFraction },
        )
        HorizontalPager(pager, userScrollEnabled = enabled, modifier = Modifier.weight(1f)) { index ->
            val error: @Composable () -> Unit = {
                if (appearance.error == AppearanceError.Save) {
                    ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.sensors_not_saved), stringResource(R.string.action_retry), editor::apply, actionEnabled = !appearance.saving)
                } else if (appearance.error == AppearanceError.Conflict) {
                    ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.profile_changed_elsewhere), stringResource(R.string.action_reload_profile), editor::reloadSaved, actionEnabled = !appearance.saving)
                }
            }
            if (draft == null || SensorsPage.entries[index] == SensorsPage.Defaults) {
                ds.cooltool.cockpit.component.CtSettingsColumn(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(bottom = LocalBottomBarInset.current),
                    spacing = 8.dp, obscuredBottom = ds.cooltool.designsystem.LocalBottomBarInset.current,
                ) {
                    if (draft == null) {
                        if (appearance.error == AppearanceError.Load) {
                            ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.sensors_not_loaded), stringResource(R.string.action_retry), editor::retryLoad)
                        } else ds.cooltool.cockpit.component.CtLoading()
                        return@CtSettingsColumn
                    }
                    SettingsSectionHeader(stringResource(R.string.measurement))
                    GlobalSamplingControls(sampling, samplingEditor, enabled)
                    IntervalVernier(stringResource(R.string.chart_update_interval), draft.chartMillis, editable,
                        default = AppearanceDefaults.chartMillis, icon = ds.cooltool.cockpit.icon.CockpitIcon.Time) {
                        editor.change(draft.copy(chartMillis = it))
                    }
                    SettingsSectionDivider()
                    SensorDefaultControls(draft, editable, editor::change)
                    error()
                }
                return@HorizontalPager
            }
            val (custom, listedBuiltIn) = remember(listed) { listed.partition { it.isCustom } }
            val builtIn = remember(listedBuiltIn, builtInOrder) { listedBuiltIn.arrangedBy(builtInOrder) }
            // Each section reorders only within itself: predefined order is global, custom order per profile.
            val predefined = rememberSensorRows(builtIn, draft, snapshot, missingShellLink, canNavigate, editable, openSensor, editor::change,
                saving = false, move = { id, index ->
                    arrangeBuiltIn(builtIn.map { it.storageKey }.moved(builtIn.indexOf(id), index))
                })
            val user = rememberSensorRows(custom, draft, snapshot, missingShellLink, canNavigate, editable, openSensor, editor::change,
                saving = appearance.saving,
                move = { id, index -> editor.state.value.draft?.let { editor.change(it.withCustomSensorMoved(id, index)) } },
                actions = CustomRowActions(delete = deleteCustom, duplicate = duplicateCustom))
            CatalogList(
                predefined, builtIn.count { it !in draft.disabledMetrics },
                user, custom.count { it !in draft.disabledMetrics },
                error = if (appearance.error == AppearanceError.Save || appearance.error == AppearanceError.Conflict) error else null,
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ds.cooltool.cockpit.component.CtButton(stringResource(R.string.add_custom_sensor), addCustom,
                        enabled = canNavigate && editable, style = ds.cooltool.cockpit.component.CtButtonStyle.Outline,
                        icon = ds.cooltool.cockpit.icon.CockpitIcon.Add)
                }
            }
        }
    }
    }
}

@Composable
private fun CatalogList(
    builtIn: ReorderableRows, enabledBuiltIn: Int,
    custom: ReorderableRows, enabledCustom: Int,
    error: (@Composable () -> Unit)?,
    add: @Composable () -> Unit,
) {
    val inset = LocalBottomBarInset.current
    val padding = SettingsGeometry.pagePadding
    val predefinedHeader = @Composable { SettingsSectionHeader(stringResource(R.string.sensors_predefined), count = enabledBuiltIn) }
    val customHeader = @Composable { SettingsSectionHeader(stringResource(R.string.sensors_custom), count = enabledCustom) }
    // Keep TV's row-wise focus traversal and bring-into-view policy.
    if (ds.cooltool.cockpit.theme.isTelevision) {
        val scroll = rememberScrollState()
        ProvideReorderAutoScroll(scroll) { viewport ->
            ds.cooltool.cockpit.component.CtSettingsColumn(
                Modifier.fillMaxSize().then(viewport).verticalScroll(scroll).padding(bottom = inset),
                spacing = 8.dp, obscuredBottom = inset,
            ) {
                predefinedHeader()
                builtIn.ColumnItems()
                SettingsSectionDivider()
                customHeader()
                custom.ColumnItems()
                add()
                error?.invoke()
            }
        }
        return
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    CompositionLocalProvider(ds.cooltool.cockpit.component.LocalRowContentPadding provides padding) {
        ProvideReorderAutoScroll(list) { viewport ->
            LazyColumn(Modifier.fillMaxSize().then(viewport), list, contentPadding = PaddingValues(top = padding, bottom = padding + inset)) {
                item("predefined") { Box(Modifier.padding(horizontal = padding).padding(bottom = 8.dp)) { predefinedHeader() } }
                rows(builtIn)
                item("divider") { ds.cooltool.cockpit.component.CtDivider(Modifier.padding(vertical = 8.dp)) }
                item("custom") { Box(Modifier.padding(horizontal = padding).padding(bottom = 8.dp)) { customHeader() } }
                rows(custom)
                item("add") { Box(Modifier.padding(horizontal = padding).padding(top = 8.dp)) { add() } }
                if (error != null) item("error") { Box(Modifier.padding(horizontal = padding).padding(top = 8.dp)) { error() } }
            }
        }
    }
}

private fun LazyListScope.rows(section: ReorderableRows) {
    // Anchor scrolling to the slot, including when dragging the top visible row.
    // Scope remembered state to the metric so it cannot migrate to a different row.
    items(section.keys.size, contentType = { "sensor" }) { index ->
        key(section.keys[index]) { section.item(index) }
    }
}

@Composable
private fun ReorderableRows.ColumnItems() {
    Column(Modifier.ctFullWidthContent().fillMaxWidth()) {
        keys.forEachIndexed { index, id -> key(id) { item(index) } }
    }
}

/** Custom actions are exposed by swipe, accessibility and the TV menu. */
private class CustomRowActions(val delete: (PanelMetric) -> Unit, val duplicate: (PanelMetric) -> Unit)

/**
 * One list row per sensor, shared by the built-in and custom sections. A long press and drag moves
 * a row within its own section ([move]).
 */
@Composable
private fun rememberSensorRows(
    ids: List<PanelMetric>, draft: PanelAppearance, snapshot: State<PanelSnapshot>, missingShellLink: Set<PanelMetric>,
    canNavigate: Boolean, editable: Boolean,
    openSensor: (PanelMetric) -> Unit, change: (PanelAppearance) -> Unit,
    saving: Boolean, move: (PanelMetric, Int) -> Unit, actions: CustomRowActions? = null,
): ReorderableRows {
    val words = ds.cooltool.panel.readingWords()
    val byKey = remember(ids) { ids.associateBy { it.storageKey } }
    // At most one custom row is swiped open at a time.
    var swiped by remember { mutableStateOf<PanelMetric?>(null) }
    val valueWidth = with(androidx.compose.ui.platform.LocalDensity.current) { Cockpit.type.data.style.fontSize.toDp() * 5.4f }
    // Row callbacks read the latest values, so a draft change recomposes only rows whose content changed.
    val currentDraft by rememberUpdatedState(draft)
    val currentChange by rememberUpdatedState(change)
    val currentOpen by rememberUpdatedState(openSensor)
    val currentMove by rememberUpdatedState(move)
    val currentActions by rememberUpdatedState(actions)
    // Saving briefly blocks navigation; read at use so the flip does not recompose every row.
    val currentCanNavigate by rememberUpdatedState(canNavigate)
    val callbacks = remember {
        SensorRowCallbacks(
            canNavigate = { currentCanNavigate },
            open = { if (currentCanNavigate) currentOpen(it) },
            toggle = { metric, on -> currentChange(currentDraft.withSensorEnabled(metric, on)) },
            move = { metric, index -> if (currentCanNavigate) currentMove(metric, index) },
            duplicate = { currentActions?.duplicate?.invoke(it) },
            delete = { currentActions?.delete?.invoke(it) },
            swipe = { metric, open -> swiped = if (open) metric else swiped.takeUnless { it == metric } },
        )
    }
    val hasActions = actions != null
    return rememberReorderableRows(
        remember(ids) { ids.map { it.storageKey } }, editable && canNavigate, saving,
        move = { key, index -> byKey[key]?.let { currentMove(it, index) } },
    ) { key, position, last, rowModifier, _ ->
        val metric = byKey.getValue(key)
        val on = metric !in draft.disabledMetrics
        val needsShellLink = metric in missingShellLink
        // Placement stays in the subtitle; missing Shell Link replaces the reading,
        // including disabled rows before any source has sampled.
        val subtitle = sensorPresentation(metric in draft.visibleMetrics, metric in draft.gauges, metric in draft.historyMetrics)
        val reading by remember(snapshot, metric) { snapshot.catalogReading(metric) }
        val sample = reading ?: MetricSample()
        // Resolved on every pass: a conditional composable call here would shift the row's group
        // and recreate its switch mid-animation.
        val status = sampleStatusText(sample, words)
        val live = sample.takeIf {
            on && it.value != null && it.state.hasReading
        }?.let { draft.formatReading(metric, it, words) }
            ?: status.takeIf { on && sample.state != SampleState.Waiting }
        SensorRow(
            metric, words.title(metric, draft.registry), subtitle, live, on, needsShellLink,
            failed = on && failureBrief(sample) != null,
            loading = on && !needsShellLink && sample.state == SampleState.Waiting,
            icon = draft.listIcon(metric),
            iconTint = androidx.compose.ui.graphics.Color(draft.sensorArgb(metric, reading)).copy(alpha = 1f),
            valueWidth = valueWidth, position = position, last = last,
            editable = editable, hasActions = hasActions,
            swiped = swiped == metric, callbacks = callbacks, modifier = rowModifier,
        )
    }
}

/** Stable row callbacks; each reads the screen's current draft and handlers when invoked. */
private class SensorRowCallbacks(
    val canNavigate: () -> Boolean,
    val open: (PanelMetric) -> Unit,
    val toggle: (PanelMetric, Boolean) -> Unit,
    val move: (PanelMetric, Int) -> Unit,
    val duplicate: (PanelMetric) -> Unit,
    val delete: (PanelMetric) -> Unit,
    val swipe: (PanelMetric, Boolean) -> Unit,
)

@Composable
private fun SensorRow(
    metric: PanelMetric, title: String, subtitle: String, live: String?, on: Boolean, needsShellLink: Boolean,
    failed: Boolean, loading: Boolean, icon: ds.cooltool.cockpit.icon.CockpitIcon, iconTint: androidx.compose.ui.graphics.Color,
    valueWidth: androidx.compose.ui.unit.Dp, position: Int, last: Boolean,
    editable: Boolean, hasActions: Boolean, swiped: Boolean,
    callbacks: SensorRowCallbacks, modifier: Modifier,
) {
    val cloneNamed = stringResource(R.string.action_clone_named, title)
    val deleteNamed = stringResource(R.string.action_delete_named, title)
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)
    val enabledNamed = stringResource(R.string.sensor_enabled_named, title)
    val television = ds.cooltool.cockpit.theme.isTelevision
    var actionsOpen by remember(metric) { mutableStateOf(false) }
    val rowFocus = remember(metric) { FocusRequester() }
    val switchFocus = remember(metric) { FocusRequester() }
    val row = @Composable { modifier: Modifier ->
    ds.cooltool.cockpit.component.CtListRow(
        title, onClick = { callbacks.open(metric) },
        onLongClick = if (television && editable) ({ if (callbacks.canNavigate()) actionsOpen = true }) else null,
        longClickLabel = if (television) stringResource(R.string.tv_sensor_actions) else null,
        modifier = modifier.then(if (television) Modifier.focusRequester(rowFocus)
            .focusProperties { right = switchFocus } else Modifier).semantics {
            customActions = buildList {
                if (hasActions && editable) {
                    add(CustomAccessibilityAction(cloneNamed) { callbacks.duplicate(metric); true })
                    add(CustomAccessibilityAction(deleteNamed) { callbacks.delete(metric); true })
                }
                if (editable && position > 0) add(CustomAccessibilityAction(moveUp) { callbacks.move(metric, position - 1); true })
                if (editable && !last) add(CustomAccessibilityAction(moveDown) { callbacks.move(metric, position + 1); true })
            }
        },
        titleContent = {
            BouncingOverflowText(title, if (on) Cockpit.colors.fg else Cockpit.colors.fg2, Cockpit.type.body.style)
        },
        icon = icon,
        iconTint = iconTint,
        subtitleContent = {
            BouncingOverflowText(subtitle, Cockpit.colors.fg2, Cockpit.type.secondary.style)
        },
        value = live.takeUnless { needsShellLink }, off = !on,
        // A value that does not fit the readout column scrolls, like the title and subtitle.
        valueContent = when {
            needsShellLink -> ({ CtChip(stringResource(R.string.title_shell_link)) })
            loading || live == null -> null
            else -> ({
                Box(Modifier.width(valueWidth)) {
                    // A failure reads in the secondary gray, so it never passes for a value.
                    BouncingOverflowText(live, when {
                        !on -> Cockpit.colors.fg3
                        failed -> Cockpit.colors.fg2
                        else -> Cockpit.colors.fg
                    }, Cockpit.type.data.style, alignEnd = true)
                }
            })
        },
        last = last,
        valueLoading = loading, reserveValueSpace = true,
        chevron = false,
    ) {
        if (television) Box {
            ds.cooltool.cockpit.component.CtMenu(actionsOpen, { actionsOpen = false }) {
                ds.cooltool.cockpit.component.CtMenuItem(moveUp, {
                    actionsOpen = false; callbacks.move(metric, position - 1)
                }, enabled = editable && callbacks.canNavigate() && position > 0)
                ds.cooltool.cockpit.component.CtMenuItem(moveDown, {
                    actionsOpen = false; callbacks.move(metric, position + 1)
                }, enabled = editable && callbacks.canNavigate() && !last)
                if (hasActions) {
                    ds.cooltool.cockpit.component.CtMenuItem(cloneNamed, {
                        actionsOpen = false; callbacks.duplicate(metric)
                    }, enabled = editable)
                    ds.cooltool.cockpit.component.CtMenuItem(deleteNamed, {
                        actionsOpen = false; callbacks.delete(metric)
                    }, enabled = editable, critical = true)
                }
            }
        }
        val switchModifier = if (television) {
            Modifier.focusRequester(switchFocus).focusProperties { left = rowFocus }
        } else {
            // Marquees redraw the window every frame. Cache the shadowed switch only
            // in the lazy catalog, where layer count is bounded by the viewport.
            Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        }
        ds.cooltool.cockpit.component.CtSwitch(
            on, { callbacks.toggle(metric, it) },
            switchModifier.semantics { contentDescription = enabledNamed },
            enabled = editable,
        )
    }
    }
    if (!hasActions || television) row(modifier)
    else ds.cooltool.cockpit.component.CtSwipeReveal(
        swiped, { open -> callbacks.swipe(metric, open) },
        listOf(
            ds.cooltool.cockpit.component.CtSwipeAction(stringResource(R.string.action_clone), ds.cooltool.cockpit.icon.CockpitIcon.Copy,
                { callbacks.duplicate(metric) }),
            ds.cooltool.cockpit.component.CtSwipeAction(stringResource(R.string.action_delete), ds.cooltool.cockpit.icon.CockpitIcon.Trash,
                { callbacks.delete(metric) }, critical = true),
        ),
        modifier, enabled = editable,
    ) { row(Modifier) }
}
