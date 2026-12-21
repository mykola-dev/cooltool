package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import ds.cooltool.engine.AppearanceEditState
import ds.cooltool.engine.AppearanceEditor
import ds.cooltool.engine.AppearanceError
import ds.cooltool.engine.PositionEditState
import ds.cooltool.engine.PositionEditor
import ds.cooltool.engine.PositionError
import ds.cooltool.metrics.PanelSnapshot
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.overlay.PanelSpace
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.designsystem.LocalBottomBarInset

internal enum class PanelPage(@androidx.annotation.StringRes val title: Int) {
    Layout(R.string.page_layout), Style(R.string.page_style), Position(R.string.page_position);

    fun editToFinish(appearanceDirty: Boolean, positionDirty: Boolean): PanelPage? = when {
        this == Position && appearanceDirty -> Layout
        this != Position && positionDirty -> Position
        else -> null
    }
}

/** After the screen's 240 ms entry fade, with a little slack. */
private const val PreloadDelayMillis = 300L

internal enum class SensorDetailPage(val title: Int) {
    General(R.string.page_general), Label(R.string.place_label), Gauge(R.string.gauge), Chart(R.string.page_chart)
}

internal val LocalOpenSensorSettings = staticCompositionLocalOf<(PanelMetric, SensorDetailPage) -> Unit> { { _, _ -> } }

/** Appearance pages share one draft; position has a separate edit transaction. */
@Composable
internal fun PanelSettingsScreen(
    appearance: AppearanceEditState,
    appearanceEditor: AppearanceEditor,
    position: PositionEditState,
    positionEditor: PositionEditor,
    snapshot: State<PanelSnapshot>,
    space: PanelSpace?,
    navigationEnabled: Boolean,
    ensurePanel: () -> Unit = {},
    /** The Power joystick is moving the panel: keep its position draft open on every page. */
    positionHeld: Boolean = false,
) {
    val pager = rememberPagerState { PanelPage.entries.size }
    val scope = rememberCoroutineScope()
    // A swipe crossing its midpoint must not open/save another editor session.
    val page = PanelPage.entries[pager.settledPage]
    val editingPosition = page == PanelPage.Position
    val appearanceDirty = editingPosition && appearance.draft?.let { it != appearance.saved } == true
    val positionDirty = !editingPosition && position.draft?.let { it != position.saved } == true
    val pendingEdit = page.editToFinish(appearanceDirty, positionDirty)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // Changes within the current draft do not switch editing sessions.
    val canOpen = if (editingPosition) position.draft == null && position.saved != null && !position.saving
        else appearance.draft == null && appearance.saved != null && !appearance.saving
    LaunchedEffect(page, if (editingPosition) appearance else position, canOpen, lifecycle, positionHeld) {
        if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        if (page == PanelPage.Position) {
            if (appearance.saving) return@LaunchedEffect
            if (pendingEdit == PanelPage.Layout) {
                if (appearance.error != null) pager.scrollToPage(PanelPage.Layout.ordinal)
                else appearanceEditor.apply()
                return@LaunchedEffect
            }
            if (appearance.draft != null) appearanceEditor.cancel()
            if (canOpen) positionEditor.begin()
        } else {
            if (position.saving || positionHeld) return@LaunchedEffect
            if (pendingEdit == PanelPage.Position) {
                if (position.error != null) pager.scrollToPage(PanelPage.Position.ordinal)
                else positionEditor.apply()
                return@LaunchedEffect
            }
            if (position.draft != null) positionEditor.cancel()
            if (canOpen) appearanceEditor.begin()
        }
    }
    Column(Modifier.fillMaxSize()) {
        ds.cooltool.cockpit.component.CtTabs(
            PanelPage.entries.map { stringResource(it.title) }, pager.currentPage,
            onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
            modifier = Modifier.cockpitTabBar(),
            enabled = navigationEnabled,
            inkPosition = { pager.currentPage + pager.currentPageOffsetFraction },
        )
        // Composition runs on the main thread, so the hidden editors are prepared only once the
        // screen has entered (its fade lasts 240 ms), one page per step, never during a swipe.
        // Afterwards every page stays composed, so a tab jump never composes one mid-animation.
        // The pager still composes any page entering the viewport before then.
        val tv = ds.cooltool.cockpit.theme.isTelevision
        var preloaded by remember { mutableIntStateOf(0) }
        val ready = if (editingPosition) position.draft != null || position.saved != null
            else appearance.draft != null || appearance.saved != null
        if (!tv && ready) {
            LaunchedEffect(Unit) {
                if (preloaded > 0) return@LaunchedEffect
                withFrameNanos { }
                kotlinx.coroutines.delay(PreloadDelayMillis)
                for (pages in 1 until PanelPage.entries.size) {
                    snapshotFlow { pager.isScrollInProgress }.first { !it }
                    preloaded = pages
                    withFrameNanos { }
                    withFrameNanos { }
                }
            }
        }
        HorizontalPager(
            state = pager, userScrollEnabled = navigationEnabled,
            // TV has no swiping; composing only the shown page keeps remote focus on it.
            beyondViewportPageCount = if (tv) 0 else preloaded,
            key = { PanelPage.entries[it].name },
            modifier = Modifier.weight(1f),
        ) { index ->
            val item = PanelPage.entries[index]
            val hasContent = if (item == PanelPage.Position) position.draft != null || position.saved != null
                else appearance.draft != null || appearance.saved != null
            val loadFailed = if (item == PanelPage.Position) position.error == PositionError.Load
                else appearance.error == AppearanceError.Load
            if (!hasContent && !loadFailed) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ds.cooltool.cockpit.component.CtLoading()
                }
                return@HorizontalPager
            }
            ds.cooltool.cockpit.component.CtSettingsColumn(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(bottom = LocalBottomBarInset.current),
                spacing = 8.dp, obscuredBottom = ds.cooltool.designsystem.LocalBottomBarInset.current,
            ) {
                if (item == PanelPage.Position) {
                    if (hasContent) {
                        PositionScreen(
                            position.copy(
                                draft = position.draft ?: position.saved,
                            ),
                            positionEditor, space,
                            ensurePanel = ensurePanel,
                        )
                    } else if (position.error == PositionError.Load) {
                        ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.panel_position_not_loaded), stringResource(R.string.action_retry), positionEditor::retryLoad)
                    }
                } else if (hasContent) {
                    // Neighbor pages stay composed for swiping; while one is not shown it keeps the
                    // appearance it last showed, so a live slider on this page does not also
                    // recompose (and re-measure) the others on every step.
                    val live = appearance.copy(draft = appearance.draft ?: appearance.saved)
                    val shown = pager.currentPage == index || pager.isScrollInProgress
                    val kept = remember(shown) { live }
                    AppearanceScreen(if (shown) live else kept, appearanceEditor, snapshot, item)
                } else if (appearance.error == AppearanceError.Load) {
                    ds.cooltool.cockpit.component.CtErrorBox(stringResource(R.string.panel_appearance_not_loaded), stringResource(R.string.action_retry), appearanceEditor::retryLoad)
                }
            }
        }
    }
}
