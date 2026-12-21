package ds.cooltool

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.access.notGranted
import ds.cooltool.access.runtime.AccessRequester
import ds.cooltool.access.runtime.AccessUi
import ds.cooltool.access.runtime.LocalAccess
import ds.cooltool.access.runtime.OverlayAccess
import ds.cooltool.access.runtime.PreciseLocationAccess
import ds.cooltool.metrics.accessRequirements
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import ds.cooltool.cockpit.effect.screenEnter
import ds.cooltool.designsystem.LocalBottomBarInset
import ds.cooltool.metrics.hasAudio
import ds.cooltool.metrics.PanelSnapshot
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.SampleState
import kotlinx.coroutines.flow.first
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SensorRegistry
import ds.cooltool.metrics.CustomBinding
import ds.cooltool.metrics.CustomRecipe
import ds.cooltool.metrics.CustomSourceKind
import ds.cooltool.metrics.differsFromPreset
import ds.cooltool.metrics.suggestIcon
import ds.cooltool.metrics.hasPreset
import ds.cooltool.metrics.withPresetRestored
import ds.cooltool.metrics.withCustomDefinition
import ds.cooltool.metrics.withDistributedColors
import ds.cooltool.sensors.GnssService
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import ds.cooltool.overlay.PanelState
import kotlinx.coroutines.launch
import ds.cooltool.metrics.EqualizerSource
import kotlinx.coroutines.flow.flowOf
import timber.log.Timber

class MainActivity : ComponentActivity() {
    private val graph get() = application as CoolToolApplication
    private val model by viewModels<HomeViewModel>()
    private var gnssStartError by mutableStateOf<String?>(null)
    /** The page's single toast; panel start warnings are shown from outside composition. */
    private val toasts = ds.cooltool.cockpit.component.CtToastState()
    private val customEdits = ds.cooltool.custom.CustomEditSession()
    /** Every grant goes through this one requester; the states live in [CoolToolApplication.accessManager]. */
    private lateinit var requester: AccessRequester
    private var projectionRequestError by mutableStateOf<String?>(null)
    private var equalizerRequestPending by mutableStateOf(false)
    private val playbackProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        equalizerRequestPending = false
        val requestedAt = model.playbackConsentStopRevision
        model.playbackConsentStopRevision = null
        if (result.resultCode == RESULT_OK && result.data != null &&
            requestedAt != null && requestedAt == graph.panelControl.stopRevision &&
            graph.appearanceEditor.state.value.effective.hasAudio &&
            graph.appearanceEditor.state.value.effective.equalizerSource == EqualizerSource.PlaybackAlt) {
            projectionRequestError = null
            model.pendingPlaybackConsent = PendingPlaybackConsent(result.resultCode, result.data!!, requestedAt)
            startApprovedPlaybackIfReady()
        } else projectionRequestError = getString(R.string.playback_not_started)
    }
    private fun requestEqualizerAudio() {
        if (equalizerRequestPending) return
        equalizerRequestPending = true
        lifecycleScope.launch {
            try {
                val source = graph.appearanceEditor.state.value.effective.equalizerSource
                if (source == EqualizerSource.PlaybackAlt && Build.VERSION.SDK_INT < 29) return@launch
                if (!requester.request(Access.Microphone).granted) return@launch
                if (graph.appearanceEditor.state.value.effective.equalizerSource != source) return@launch
                if (!OverlayAccess.check(this@MainActivity).granted) return@launch
                if (source == EqualizerSource.PlaybackAlt && !graph.panelControl.projectionActive.value) {
                    startApprovedPlaybackIfReady()
                } else enableEqualizerAudio()
            } finally { equalizerRequestPending = false }
        }
    }

    private fun requestPlaybackSharing() {
        val style = graph.appearanceEditor.state.value.effective
        if (equalizerRequestPending || Build.VERSION.SDK_INT < 29 || !style.hasAudio ||
            style.equalizerSource != EqualizerSource.PlaybackAlt || graph.panelControl.projectionActive.value ||
            model.pendingPlaybackConsent != null) return
        equalizerRequestPending = true
        projectionRequestError = null
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val consent = if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(
                android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
            model.playbackConsentStopRevision = graph.panelControl.stopRevision
            playbackProjection.launch(consent)
        } catch (_: ActivityNotFoundException) {
            equalizerRequestPending = false
            projectionRequestError = getString(R.string.playback_unavailable)
        }
    }

    /** Consent may be granted before Microphone/overlay; consume its token once all are ready. */
    private fun startApprovedPlaybackIfReady() {
        val pending = model.pendingPlaybackConsent ?: return
        val style = graph.appearanceEditor.state.value.effective
        if (pending.stopRevision != graph.panelControl.stopRevision || !style.hasAudio ||
            style.equalizerSource != EqualizerSource.PlaybackAlt) {
            model.pendingPlaybackConsent = null
            return
        }
        if (!ds.cooltool.access.runtime.MicrophoneAccess.check(this).granted || !OverlayAccess.check(this).granted) return
        model.pendingPlaybackConsent = null
        graph.panelControl.startPlaybackCapture(pending.resultCode, pending.data, pending.stopRevision)
    }
    private fun enableEqualizerAudio() {
        if (graph.panelControl.state.value in setOf(PanelState.Off, PanelState.StartFailed, PanelState.PermissionRequired)) startOrAsk()
        else graph.panelControl.retryEqualizer()
    }

    /** Import (Profiles) and Restore (Backup) both open either kind of file: a backup goes to Restore. */
    private val documents = ProfileDocuments(this) { model.profilesPage = it }
    private val customDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val metric = model.sensorMetric ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        val location = graph.customDocuments.take(uri)
        if (location == null) {
            gnssStartError = getString(R.string.document_access_not_kept)
            return@registerForActivityResult
        }
        val draft = graph.appearanceEditor.state.value.draft ?: return@registerForActivityResult
        val sensor = draft.registry.customSensor(metric) ?: return@registerForActivityResult
        val recipe = (sensor.recipe ?: CustomRecipe(pattern = "(.+)")).copy(sourceKind = CustomSourceKind.Document)
        graph.appearanceEditor.change(draft.withCustomDefinition(
            sensor.copy(recipe = recipe, binding = CustomBinding(CustomSourceKind.Document, location)), draft.ranges[metric]))
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !graph.preferencesReady.value }
        super.onCreate(savedInstanceState)
        requester = AccessRequester(this, graph.accessManager, ::openShellLinkScreen)
        graph.customDocuments // Starts releasing document grants no profile references.
        if (BuildConfig.DEBUG && savedInstanceState == null && intent.getBooleanExtra(DebugDistributeColors, false)) {
            distributeColorsForDebug()
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            // Live editors change their drafts on every Vernier or color tick. This scope reads
            // only derived facts; the full states are read inside the slots that render them.
            val samplingState = graph.samplingEditor.state.collectAsStateWithLifecycle()
            val sampling by samplingState
            val profileState = graph.profiles.state.collectAsStateWithLifecycle()
            val profiles by profileState
            val profileUi by remember(profileState) { profileState.navigationFacts() }
            val backup by graph.backup.state.collectAsStateWithLifecycle()
            val previewFlow = remember(model.sensorMetric, model.tab, model.profilesOpen, model.shellLinkOpen, profileUi.previewing) {
                when {
                    model.sensorMetric != null -> flowOf(PanelSnapshot())
                    model.tab == SettingsTab.Panel && !model.profilesOpen && !model.shellLinkOpen && !profileUi.previewing -> graph.monitor.preview
                    else -> flowOf(PanelSnapshot())
                }
            }
            val snapshot = previewFlow.collectAsStateWithLifecycle(PanelSnapshot())
            val panel by graph.panelControl.state.collectAsStateWithLifecycle()
            val projectionActive by graph.panelControl.projectionActive.collectAsStateWithLifecycle()
            val permission by model.permission.collectAsStateWithLifecycle()
            // Read where needed, never here: a held joystick changes the position draft every
            // frame, and reading it in this scope would recompose the whole page each time.
            val positionState = graph.positionEditor.state.collectAsStateWithLifecycle()
            val positionOpen by remember { derivedStateOf { positionState.value.draft != null } }
            val appearanceState = graph.appearanceEditor.state.collectAsStateWithLifecycle()
            val appearance by appearanceState
            val appearanceSaving by remember { derivedStateOf { appearanceState.value.saving } }
            val samplingSaving by remember { derivedStateOf { samplingState.value.saving } }
            val appearanceDrafting by remember { derivedStateOf { appearanceState.value.draft != null } }
            val samplingDrafting by remember { derivedStateOf { samplingState.value.draft != null } }
            val appearanceLoaded by remember { derivedStateOf { appearanceState.value.saved != null } }
            val samplingLoaded by remember { derivedStateOf { samplingState.value.saved != null } }
            val editedRegistry by remember {
                derivedStateOf { appearanceState.value.let { (it.draft ?: it.saved)?.registry } }
            }
            val equalizerRequest by remember {
                derivedStateOf { appearanceState.value.effective.let { it.hasAudio to it.equalizerSource } }
            }
            val gnssActive by graph.gnssSource.activeState.collectAsStateWithLifecycle()
            val accessStates by graph.accessManager.state.collectAsStateWithLifecycle()
            val notificationAllowed = accessStates[Access.Notifications]?.granted == true
            val overlayAllowed = accessStates[Access.Overlay]?.granted == true
            // Notifications turned on: the panel's notification returns.
            LaunchedEffect(notificationAllowed) {
                if (notificationAllowed) graph.panelControl.refreshNotification()
            }
            // The GNSS sensor page requests GPS itself, only while it is visible; elsewhere
            // (the sensor list included) GNSS is observed, and the panel owns the active service.
            val gnssPageOpen = model.sensorMetric == PanelMetric.GnssSatellites && !model.profilesOpen
            androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
                graph.appVisible.value = true
                onStopOrDispose { graph.appVisible.value = false }
            }
            androidx.lifecycle.compose.LifecycleStartEffect(gnssPageOpen) {
                graph.gnssSource.foreground.value = gnssPageOpen
                onStopOrDispose { graph.gnssSource.foreground.value = false }
            }
            val dataUsageSince by graph.dataUsageStart.since.collectAsStateWithLifecycle()
            val dataUsage = remember(dataUsageSince) { DataUsageControl(dataUsageSince) { graph.dataUsageStart.reset() } }
            val accessUi = remember(accessStates) {
                AccessUi(accessStates, graph.accessManager::handler,
                    request = { access -> lifecycleScope.launch { requester.request(access) } },
                    requestFor = ::requestForSensor, openSettings = requester::openSettings)
            }
            val runOnStartup by graph.runOnStartup.enabled.collectAsStateWithLifecycle()
            val updatesEnabled by graph.updater.enabled.collectAsStateWithLifecycle()
            val update by graph.updater.state.collectAsStateWithLifecycle()
            val autoDismiss by graph.notificationAutoDismiss.enabled.collectAsStateWithLifecycle()
            val builtInOrder by graph.sensorListOrder.builtIn.collectAsStateWithLifecycle()
            val space by graph.panelControl.space.collectAsStateWithLifecycle()
            val shellLink by graph.shellLink.state.collectAsStateWithLifecycle()
            val homeAssistant by graph.homeAssistant.settings.collectAsStateWithLifecycle()
            val homeAssistantUi = remember(homeAssistant.configured) {
                ds.cooltool.homeassistant.HomeAssistantUi(homeAssistant.configured, graph.customReader.homeAssistant::entity,
                    openPicker = { metric -> if (model.sensorMetric == metric) model.entityPickerOpen = true },
                    openSetup = ::openHomeAssistantScreen)
            }
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            LaunchedEffect(accessStates, equalizerRequest,
                panel, model.pendingPlaybackConsent, lifecycle) {
                if (lifecycle.isAtLeast(Lifecycle.State.RESUMED)) startApprovedPlaybackIfReady()
            }
            val active = panel == PanelState.Attached || panel == PanelState.Suspended
            // Power held as a joystick: its live deflection drives the panel position.
            val powerDeflection = remember { mutableStateOf<ds.cooltool.metrics.PositionVector?>(null) }
            val powerHeld by remember { powerDeflection.isHeld() }
            val powerMove = rememberPanelMove(graph.positionEditor, space)
            // begin() is a no-op while a draft is open; it only guards against a page closing it.
            PositionDrive(powerDeflection, { graph.positionEditor.begin(); powerMove(it) })
            // Off the Panel page nothing else owns the draft the Power joystick opened; close
            // it once the live save landed so Back keeps meaning "go back".
            LaunchedEffect(model.tab, powerHeld) {
                if (model.tab == SettingsTab.Panel || powerHeld) return@LaunchedEffect
                snapshotFlow { positionState.value }.collect { position ->
                    if (position.draft != null && position.draft == position.saved && !position.saving) graph.positionEditor.cancel()
                }
            }
            LaunchedEffect(lifecycle) {
                if (lifecycle.isAtLeast(Lifecycle.State.RESUMED)) graph.panelControl.reconcile()
            }
            // Live editors keep writing their latest draft after navigation (cancel is a
            // no-op while dirty), so their background writes must not grey out the shell
            // on every Vernier tick. Only Apply-style editors block navigation while saving.
            val profilesBusy = rememberShownBusy(profileUi.busy)
            val navigationEnabled = !profilesBusy && !backup.busy &&
                (graph.positionEditor.liveSave || !positionState.value.saving) &&
                (graph.appearanceEditor.liveSave || !appearanceSaving) &&
                (graph.samplingEditor.liveSave || !samplingSaving)
            val settingsEnabled = !profilesBusy && !backup.busy
            val subpage = model.profilesOpen || profileUi.previewing || backup.preview != null ||
                model.sensorMetric != null || model.shellLinkOpen || model.homeAssistantOpen
            val pickerOpen = model.entityPickerOpen && model.sensorMetric != null
            val navigateBack: () -> Unit = {
                if (navigationEnabled) {
                    when {
                        profileUi.previewing -> graph.profiles.cancelImport()
                        backup.preview != null -> graph.backup.cancelRestore()
                        model.shellLinkOpen -> model.shellLinkOpen = false
                        model.homeAssistantOpen -> model.homeAssistantOpen = false
                        model.profilesOpen -> model.profilesOpen = false
                        pickerOpen -> model.entityPickerOpen = false
                        model.sensorMetric != null -> {
                            graph.appearanceEditor.cancel()
                            graph.samplingEditor.cancel()
                            model.sensorMetric = null
                        }
                        else -> {
                            // Editor sessions are owned by the visible page, not destinations.
                            // Closing one alone lets that same page reopen it and swallow Back.
                            graph.positionEditor.cancel()
                            graph.appearanceEditor.cancel()
                            graph.samplingEditor.cancel()
                            model.tab = SettingsTab.Panel
                        }
                    }
                }
            }
            BackHandler(subpage || model.tab != SettingsTab.Panel, onBack = navigateBack)
            val scrollState = key(model.tab, model.profilesOpen, model.shellLinkOpen, positionOpen, appearanceDrafting, samplingDrafting, model.sensorMetric) { rememberScrollState() }
            val toasts = this@MainActivity.toasts
            // Release builds look for a newer GitHub release when settings open (docs/self-update.md).
            LaunchedEffect(Unit) {
                graph.updater.checkAutomatically()
                graph.updater.messages.collect { message ->
                    toasts.show(getString(when (message) {
                        ds.cooltool.update.UpdateMessage.UpToDate -> R.string.update_up_to_date
                        ds.cooltool.update.UpdateMessage.CheckFailed -> R.string.update_check_failed
                        ds.cooltool.update.UpdateMessage.InstallFailed -> R.string.update_install_failed
                    }), if (message == ds.cooltool.update.UpdateMessage.UpToDate) ds.cooltool.cockpit.icon.CockpitIcon.Check
                        else ds.cooltool.cockpit.icon.CockpitIcon.Alert)
                }
            }
            // One holder for every bottom-bar destination's saved state, each under its own key.
            val sensorsStateHolder = rememberSaveableStateHolder()
            // Selecting a profile recreates the profile-scoped UI below. The list's
            // viewport belongs to the destination, so keep it outside that key.
            val profilesScrollState = key(model.tab, model.profilesOpen) { rememberScrollState() }
            // The sensor page's single inspection subscription, shared by its top bar and body.
            val sensorReading = model.sensorMetric?.let { metric ->
                key(metric) {
                    remember { graph.monitor.inspect(metric) }.collectAsStateWithLifecycle(MetricSample())
                }
            } ?: remember { mutableStateOf(MetricSample()) }
            val toolbarTitle = when {
                profileUi.previewing -> stringResource(R.string.title_import_profile)
                backup.preview != null -> stringResource(R.string.title_restore_backup)
                model.profilesOpen -> stringResource(R.string.tab_profiles)
                model.shellLinkOpen -> stringResource(R.string.title_shell_link)
                model.homeAssistantOpen -> "Home Assistant"
                pickerOpen -> stringResource(R.string.title_choose_entity)
                model.sensorMetric != null ->
                    (editedRegistry ?: SensorRegistry.BuiltIn).let { registry ->
                        model.sensorMetric?.takeIf { it in registry }?.let { ds.cooltool.panel.readingWords().title(it, registry) } ?: stringResource(R.string.title_sensor)
                    }
                else -> stringResource(R.string.toolbar_app_title)
            }
            LaunchedEffect(panel, permission) {
                if (panel == PanelState.StartFailed || panel == PanelState.PermissionRequired ||
                    permission == PermissionStep.SettingsUnavailable || permission == PermissionStep.NotGranted) {
                    toasts.show(getString(statusMessage(panel, permission)), ds.cooltool.cockpit.icon.CockpitIcon.Alert)
                }
            }
            LaunchedEffect(model.sensorMetric, editedRegistry, appearanceLoaded, samplingLoaded,
                appearanceDrafting, samplingDrafting, profileUi.activeId, lifecycle) {
                if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
                val metric = model.sensorMetric
                if (metric != null) {
                    // The draft leads: a just-added custom sensor exists there before its live save lands.
                    val registry = editedRegistry
                    if (registry != null && metric !in registry) model.sensorMetric = null
                    else {
                        if (!appearanceDrafting) graph.appearanceEditor.begin()
                        if (!samplingDrafting) graph.samplingEditor.begin()
                    }
                }
            }
            ds.cooltool.cockpit.theme.CockpitTheme {
            ds.cooltool.update.UpdateDialog(update, graph.updater::update, graph.updater::skip, graph.updater::dismiss)
            CompositionLocalProvider(LocalAccess provides accessUi, LocalDataUsage provides dataUsage,
                LocalChartPanelSpace provides space,
                ds.cooltool.custom.LocalCustomEdits provides customEdits,
                ds.cooltool.homeassistant.LocalHomeAssistant provides homeAssistantUi) {
                // Profile errors are toasts, never a banner above the tabs; a load failure offers Retry.
                val profileError = profileUi.error?.text()
                val retry = stringResource(R.string.action_retry)
                val copyWord = stringResource(R.string.name_copy)
                LaunchedEffect(profileUi.error) {
                    val error = profileError ?: return@LaunchedEffect
                    if (profileUi.activeId == null) toasts.show(error, ds.cooltool.cockpit.icon.CockpitIcon.Alert, retry, graph.profiles::load)
                    else toasts.show(error, ds.cooltool.cockpit.icon.CockpitIcon.Alert)
                }
                val backupError = backup.error?.text()
                LaunchedEffect(backup.error) {
                    backupError?.let { toasts.show(it, ds.cooltool.cockpit.icon.CockpitIcon.Alert) }
                }
                Scaffold(
                    modifier = Modifier.fillMaxSize().imePadding().then(
                        if (ds.cooltool.cockpit.theme.isTelevision) Modifier.padding(horizontal = 40.dp, vertical = 16.dp)
                        else Modifier),
                    // Lifted 24 dp above the bar so the toast never covers the Power button.
                    snackbarHost = {
                        ds.cooltool.cockpit.component.CtToastHost(toasts,
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp))
                    },
                    topBar = {
                        val headerMetric = model.sensorMetric?.takeIf { !model.profilesOpen && !profileUi.previewing && !pickerOpen }
                        val headerDraft = if (headerMetric != null) appearance.draft ?: appearance.saved else null
                        SettingsToolbar(toolbarTitle, navigationEnabled, if (subpage) navigateBack else null,
                            header = if (headerMetric != null && headerDraft != null && headerMetric in headerDraft.registry) ({
                                SensorToolbarHeader(headerMetric, sensorReading.value, headerDraft, Modifier.weight(1f))
                            }) else null) {
                            if (!subpage) AppOverflowMenu(checkForUpdates = graph.updater::checkNow.takeIf { graph.updater.available })
                            // Custom sensors are deleted from the list (long press); one made from a preset
                            // offers Reset here once it no longer matches that preset.
                            else if (headerMetric?.isCustom == true && headerDraft != null && headerMetric in headerDraft.registry &&
                                headerDraft.hasPreset(headerMetric) &&
                                (headerDraft.differsFromPreset(headerMetric) || customEdits.pending == headerMetric)) {
                                ds.cooltool.cockpit.component.CtResetButton(
                                    stringResource(R.string.action_reset_preset), {
                                        val editor = graph.appearanceEditor
                                        editor.begin()
                                        editor.state.value.draft?.let { editor.change(it.withPresetRestored(headerMetric)) }
                                        customEdits.pending = null
                                        customEdits.resets++
                                    }, enabled = navigationEnabled)
                            }
                        }
                    },
                    bottomBar = {
                        if (!subpage) {
                        SettingsBottomBar(
                            selected = model.tab,
                            navigationEnabled = navigationEnabled,
                            onSelect = { tab ->
                                if (tab != model.tab) {
                                    graph.positionEditor.cancel()
                                    graph.appearanceEditor.cancel()
                                    graph.samplingEditor.cancel()
                                    graph.profiles.cancelImport()
                                    graph.backup.cancelRestore()
                                    model.profilesOpen = false
                                    model.shellLinkOpen = false
                                    model.homeAssistantOpen = false
                                    model.entityPickerOpen = false
                                    model.sensorMetric = null
                                    model.tab = tab
                                }
                            },
                            panel = panel,
                            powerEnabled = (active || panel == PanelState.Starting || profileUi.activeId != null) &&
                                panel != PanelState.Stopping && permission != PermissionStep.InSettings,
                            onPower = {
                                if (active || panel == PanelState.Starting) graph.panelControl.stop() else startOrAsk()
                            },
                            onPowerHold = {
                                graph.positionEditor.begin()
                                // Holding a stopped Power switches the panel on so it can be moved.
                                if (graph.panelControl.state.value in setOf(PanelState.Off,
                                        PanelState.StartFailed, PanelState.PermissionRequired)) startOrAsk()
                            },
                            onPowerDeflection = { vector ->
                                powerDeflection.value = vector?.let {
                                    ds.cooltool.metrics.PositionVector(it.x.toDouble(), it.y.toDouble()).unitDisk()
                                }
                            },
                        )
                        }
                    },
                ) { insets ->
                    // Profile-scoped pages start over on another profile. Profiles itself, the bars and
                    // the theme stay, so choosing a profile does not rebuild the whole screen.
                    key(profileUi.activeId.takeUnless { model.profilesOpen || model.tab == SettingsTab.Profiles }) {
                    // Mockup screen-in: each destination fades in while rising 8 dp.
                    val screen = Modifier.screenEnter(listOf(model.tab, model.profilesOpen,
                        model.sensorMetric, profileUi.previewing, backup.preview != null, model.homeAssistantOpen, pickerOpen))
                        // TV: end the page a hair above the bar's (opaque) bottom edge. Content still shows
                        // through the cradle, but the page's focus groups no longer share the bar's bottom,
                        // so D-pad Up from the bar finds them instead of skipping to the tabs.
                        .then(if (ds.cooltool.cockpit.theme.isTelevision) Modifier.padding(bottom = 2.dp) else Modifier)
                    if (model.tab == SettingsTab.Panel && !subpage) {
                        // Keeps the page, scroll and selection while a sensor opened from it is shown.
                        sensorsStateHolder.SaveableStateProvider("panel") {
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                            CompositionLocalProvider(LocalOpenSensorSettings provides { metric, page ->
                                graph.positionEditor.cancel()
                                model.sensorPage = page
                                model.sensorMetric = metric
                            }, LocalBottomBarInset provides insets.calculateBottomPadding(),
                                LocalEqualizerFrames provides graph.panelControl.equalizer, LocalEqualizerAccess provides ::requestEqualizerAudio,
                                LocalPlaybackProjection provides (projectionActive || model.pendingPlaybackConsent != null),
                                LocalPlaybackProjectionRequest provides ::requestPlaybackSharing,
                                LocalEqualizerRequestPending provides equalizerRequestPending,
                                LocalPlaybackProjectionError provides projectionRequestError) {
                            PanelSettingsScreen(
                                appearance, graph.appearanceEditor,
                                positionState.value, graph.positionEditor, snapshot, space, navigationEnabled,
                                 positionHeld = powerHeld,
                                 ensurePanel = {
                                     if (graph.panelControl.state.value in setOf(PanelState.Off,
                                         PanelState.StartFailed, PanelState.PermissionRequired)) startOrAsk()
                                 },
                            )
                            }
                        }
                        }
                        return@Scaffold
                    }
                    if (model.tab == SettingsTab.Sensors && !subpage) {
                        sensorsStateHolder.SaveableStateProvider("sensors") {
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                            CompositionLocalProvider(LocalBottomBarInset provides insets.calculateBottomPadding()) {
                            SensorsSettingsScreen(
                                 appearance, graph.appearanceEditor, sampling, graph.samplingEditor, settingsEnabled,
                                 openSensor = { model.sensorPage = SensorDetailPage.Sensor; model.sensorMetric = it },
                                 requestedPage = model.requestedSensorsPage,
                                 pageShown = { model.requestedSensorsPage = null },
                                 catalog = graph.monitor.catalog,
                                 addCustom = {
                                     ds.cooltool.custom.CustomSensorActions.create(graph.appearanceEditor)
                                         ?.let { model.sensorPage = SensorDetailPage.Sensor; model.sensorMetric = it }
                                 },
                                 deleteCustom = { id ->
                                     ds.cooltool.custom.CustomSensorActions.delete(id, graph.appearanceEditor,
                                         graph.samplingEditor, graph.processScope)
                                 },
                                 duplicateCustom = { id ->
                                     ds.cooltool.custom.CustomSensorActions.duplicate(id, copyWord, graph.appearanceEditor,
                                         graph.samplingEditor, graph.processScope)
                                 },
                                 builtInOrder = builtInOrder,
                                 arrangeBuiltIn = graph.sensorListOrder::setBuiltIn,
                            )
                            }
                        }
                        }
                        return@Scaffold
                    }
                    if (model.tab == SettingsTab.Advanced && !subpage) {
                        // Keeps the inner tab and scroll across bottom-bar switches and its subpages.
                        sensorsStateHolder.SaveableStateProvider("advanced") {
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                            CompositionLocalProvider(LocalBottomBarInset provides insets.calculateBottomPadding()) {
                                AdvancedScreen(
                                    overlayAllowed = overlayAllowed,
                                    gnssActive = gnssActive,
                                    stopGnss = { stopService(Intent(this@MainActivity, GnssService::class.java)) },
                                    runOnStartup = runOnStartup,
                                    setRunOnStartup = graph.runOnStartup::set,
                                    listenerAllowed = accessStates[Access.NotificationListener]?.granted == true,
                                    autoDismiss = autoDismiss,
                                    // Switching on without Read notifications opens its system screen right away;
                                    // coming back without the access switches it off again.
                                    setAutoDismiss = { on ->
                                        graph.notificationAutoDismiss.set(on)
                                        if (on && accessStates[Access.NotificationListener]?.granted != true) lifecycleScope.launch {
                                            if (!requester.request(Access.NotificationListener).granted) graph.notificationAutoDismiss.set(false)
                                        }
                                    },
                                    shellLink = shellLink,
                                    openShellLink = ::openShellLinkScreen,
                                    homeAssistantConfigured = homeAssistant.configured,
                                    openHomeAssistant = ::openHomeAssistantScreen,
                                    setHideStatusBar = graph.shellLink::setHideStatusBar,
                                    checkForUpdates = updatesEnabled.takeIf { graph.updater.available },
                                    setCheckForUpdates = graph.updater::setEnabled,
                                )
                            }
                        }
                        }
                        return@Scaffold
                    }
                    if (pickerOpen) {
                        val metric = model.sensorMetric!!
                        val draft = appearance.draft ?: appearance.saved
                        val location = draft?.registry?.customSensors?.firstOrNull { it.id == metric }?.binding
                            ?.takeIf { it.kind == ds.cooltool.metrics.CustomSourceKind.HomeAssistant }?.location
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                            CompositionLocalProvider(LocalBottomBarInset provides insets.calculateBottomPadding()) {
                                ds.cooltool.homeassistant.HomeAssistantPicker(
                                    graph.customReader.homeAssistant, homeAssistant.configured,
                                    location?.let(ds.cooltool.metrics.HomeAssistantEntityRef::parse),
                                    openSetup = ::openHomeAssistantScreen,
                                    pick = { ref, entity, previous -> pickEntity(metric, ref, entity, previous) },
                                )
                            }
                        }
                        return@Scaffold
                    }
                    val savedProfiles = if (model.profilesOpen || model.tab == SettingsTab.Profiles) profiles.saved else null
                    if (savedProfiles != null &&
                        !profileUi.previewing && backup.preview == null) {
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                            CompositionLocalProvider(LocalBottomBarInset provides insets.calculateBottomPadding()) {
                                ProfilesPages(model.profilesPage, { model.profilesPage = it }, navigationEnabled,
                                    profilesScrollState = profilesScrollState,
                                    profiles = {
                                        ProfilesScreen(profiles, graph.profiles, documents::openProfileDocument, documents::exportProfileDocument, toasts)
                                    },
                                    backup = {
                                        BackupScreen(savedProfiles, backup, documents::saveBackupDocument, documents::openBackupDocument, toasts)
                                    },
                                )
                            }
                        }
                        return@Scaffold
                    }
                    if (model.sensorMetric != null && backup.preview == null && !model.profilesOpen && model.tab != SettingsTab.Profiles) {
                        Column(Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()) {
                        model.sensorMetric?.let { metric ->
                            CompositionLocalProvider(LocalBottomBarInset provides insets.calculateBottomPadding(),
                                ds.cooltool.custom.LocalSettingsScroll provides scrollState,
                                LocalEqualizerFrames provides graph.panelControl.equalizer, LocalEqualizerAccess provides ::requestEqualizerAudio,
                                LocalPlaybackProjection provides (projectionActive || model.pendingPlaybackConsent != null),
                                LocalPlaybackProjectionRequest provides ::requestPlaybackSharing,
                                LocalEqualizerRequestPending provides equalizerRequestPending,
                                LocalPlaybackProjectionError provides projectionRequestError) {
                            SensorSettingsScreen(
                                metric, appearance, graph.appearanceEditor,
                                sampling, graph.samplingEditor, settingsEnabled,
                                { on -> if (on) prepareActiveGnss() },
                                reading = sensorReading,
                                initialPage = model.sensorPage,
                                status = {
                                    gnssStartError?.let { ds.cooltool.cockpit.component.CtErrorBox(it) }
                                    if (gnssActive && !notificationAllowed && model.tab != SettingsTab.Advanced)
                                        ds.cooltool.access.runtime.AccessGate(setOf(Access.Notifications))
                                },
                                selectDocument = {
                                    try { customDocument.launch(arrayOf("text/*", "application/octet-stream", "application/json")) }
                                    catch (_: ActivityNotFoundException) { gnssStartError = getString(R.string.picker_unavailable) }
                                },
                                openGeneral = {
                                    if (navigationEnabled) {
                                        graph.appearanceEditor.cancel()
                                        graph.samplingEditor.cancel()
                                        model.sensorMetric = null
                                        model.requestedSensorsPage = SensorsPage.Defaults
                                    }
                                },
                                previewCustom = { sensor ->
                                    val source = sensor.derivedSource
                                    if (source == null) graph.customReader.run(sensor)
                                    else graph.customReader.derived(sensor, kotlinx.coroutines.withTimeoutOrNull(15_000) {
                                        graph.monitor.inspect(source).first { it.state != SampleState.Waiting }
                                    } ?: MetricSample.waiting(ds.cooltool.metrics.ProblemKind.SourceNoReading()))
                                },
                            )
                            }
                        }
                        }
                        return@Scaffold
                    }
                    ds.cooltool.cockpit.component.CtSettingsColumn(
                        modifier = Modifier.padding(top = insets.calculateTopPadding()).then(screen).fillMaxSize()
                             .verticalScroll(scrollState)
                             .padding(bottom = insets.calculateBottomPadding()),
                        spacing = 12.dp, obscuredBottom = insets.calculateBottomPadding(),
                    ) {
                        backup.preview?.let { preview ->
                            RestorePreview(preview, !backup.busy, graph.backup)
                            return@CtSettingsColumn
                        }
                        if (model.profilesOpen || model.tab == SettingsTab.Profiles) {
                            ProfilesScreen(profiles, graph.profiles, documents::openProfileDocument, documents::exportProfileDocument, toasts)
                            return@CtSettingsColumn
                        }
                        if (gnssActive && !notificationAllowed && model.tab != SettingsTab.Advanced) {
                            ds.cooltool.access.runtime.AccessGate(setOf(Access.Notifications))
                        }
                        if (model.homeAssistantOpen) {
                            ds.cooltool.homeassistant.HomeAssistantScreen(homeAssistant, graph.homeAssistant, graph.customReader.homeAssistant)
                            return@CtSettingsColumn
                        }
                        if (model.shellLinkOpen) {
                            ShellLinkScreen(
                                shellLink, graph.shellLink.canWriteSecureSettings, notificationAllowed,
                                graph.shellLink.pairingSupported,
                                openDeveloperOptions = ::openWirelessDebugging,
                                openAboutPhone = ::openAboutPhone,
                                connect = {
                                    graph.processScope.launch {
                                        if (graph.shellLink.connect() == ds.cooltool.shelllink.ConnectOutcome.Pairing) {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { openWirelessDebugging() }
                                        }
                                    }
                                },
                                cancelPairing = graph.shellLink::cancelPairing,
                                start = { graph.processScope.launch { graph.shellLink.start(interactive = true) } },
                                stop = graph.shellLink::stop,
                                forget = graph.shellLink::forget,
                                setAutostart = graph.shellLink::setAutostart,
                            )
                            return@CtSettingsColumn
                        }
                    }
                    }
                }
            }
            }
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            graph.positionEditor.cancel()
            graph.appearanceEditor.cancel()
            graph.samplingEditor.cancel()
        }
        super.onStop()
    }

    override fun onPostResume() {
        super.onPostResume()
        graph.accessManager.refresh()
        graph.shellLink.refresh()
        // The activity was recreated while Settings was open: no request is waiting here any more.
        if (model.permissionStep == PermissionStep.InSettings && requester.inFlight == null) {
            lifecycleScope.launch { finishOverlayRequest(graph.accessManager.settle(Access.Overlay)) }
        }
    }

    /**
     * Debug builds only: gives every sensor of the active profile a distinct palette swatch.
     * `adb shell am start -n ds.cooltool.debug/ds.cooltool.MainActivity --ez distributeColors true`,
     * then restart the app so open editors start from the new revision. Not a default.
     */
    private fun distributeColorsForDebug() {
        lifecycleScope.launch {
            try {
                val swatches = ds.cooltool.designsystem.SwatchPalette.load(this@MainActivity)
                graph.profileStore.update { collection ->
                    val active = collection.active
                    collection.edit(active.id, active.revision) { content ->
                        content.copy(appearance = content.appearance.withDistributedColors(swatches))
                    }
                }
                Timber.d("Distributed palette colors over the active profile's sensors")
            } catch (error: java.io.IOException) {
                Timber.w(error, "Could not distribute colors")
            }
        }
    }

    /**
     * Switching the GNSS sensor on asks for precise location when it is missing and reports
     * system GPS being off. The panel starts the active service itself while it shows the sensor.
     */
    private fun prepareActiveGnss() {
        lifecycleScope.launch {
            if (!PreciseLocationAccess.check(this@MainActivity).granted) {
                gnssStartError = null
                if (!requester.request(Access.PreciseLocation).granted) return@launch
            }
            val location = getSystemService(android.location.LocationManager::class.java)
            if (location == null || !location.allProviders.contains(android.location.LocationManager.GPS_PROVIDER) ||
                !location.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
                gnssStartError = getString(R.string.gnss_location_off)
                return@launch
            }
            gnssStartError = null
        }
    }

    /** The overlay request's result: the panel starts on a grant, otherwise the page says what is missing. */
    private fun finishOverlayRequest(state: AccessState) {
        model.permissionStep = when (state) {
            AccessState.Granted -> PermissionStep.Idle
            AccessState.Missing -> PermissionStep.NotGranted
            is AccessState.Unsupported -> PermissionStep.SettingsUnavailable
        }
        if (state.granted) startPanel()
    }

    /** Starts the panel and warns when sensors on it need Shell Link while it is off. */
    private fun startPanel() {
        graph.panelControl.start()
        if (graph.accessManager.state.value[Access.ShellLink]?.granted == true) return
        val appearance = graph.appearanceEditor.state.value.let { it.draft ?: it.saved } ?: return
        val sampling = graph.samplingEditor.state.value.let { it.draft ?: it.saved } ?: return
        val count = appearance.requestedMetrics.count {
            Access.ShellLink in accessRequirements(it, sampling, appearance.registry)
        }
        if (count == 0) return
        toasts.show(
            resources.getQuantityString(R.plurals.shell_link_needed, count, count),
            ds.cooltool.cockpit.icon.CockpitIcon.Code, getString(R.string.action_open), ::openShellLinkScreen,
        )
    }

    /**
     * Asks for whatever [metric] needs with its current settings. Called after the sensor is
     * switched on or added to the panel, or after a method that needs more was chosen; a
     * sensor that is switched off asks for nothing. Refused: the sensor stays on and its page
     * shows what is missing.
     */
    private fun requestForSensor(metric: PanelMetric) {
        val appearance = graph.appearanceEditor.state.value.let { it.draft ?: it.saved } ?: return
        val sampling = graph.samplingEditor.state.value.let { it.draft ?: it.saved } ?: return
        if (metric !in appearance.registry || metric in appearance.disabledMetrics) return
        val missing = accessRequirements(metric, sampling, appearance.registry).notGranted(graph.accessManager.state.value)
        if (missing.isNotEmpty()) lifecycleScope.launch { missing.forEach { requester.request(it) } }
    }

    /** The Shell Link screen, opened from anywhere an access request needs it. */
    private fun openShellLinkScreen() {
        graph.positionEditor.cancel()
        graph.appearanceEditor.cancel()
        graph.samplingEditor.cancel()
        model.sensorMetric = null
        model.profilesOpen = false
        model.homeAssistantOpen = false
        model.entityPickerOpen = false
        model.tab = SettingsTab.Advanced
        model.shellLinkOpen = true
    }

    /** Advanced › Home Assistant, opened from there or from a Home Assistant sensor that needs it. */
    private fun openHomeAssistantScreen() {
        graph.positionEditor.cancel()
        graph.appearanceEditor.cancel()
        graph.samplingEditor.cancel()
        model.entityPickerOpen = false
        model.sensorMetric = null
        model.profilesOpen = false
        model.shellLinkOpen = false
        model.tab = SettingsTab.Advanced
        model.homeAssistantOpen = true
    }

    /**
     * The chooser's pick becomes the open sensor's source, name and value settings, and its icon unless
     * the user chose one (an icon the previous entity suggested still follows the pick); back to its page.
     */
    private fun pickEntity(metric: PanelMetric, ref: ds.cooltool.metrics.HomeAssistantEntityRef,
                           entity: ds.cooltool.metrics.HomeAssistantEntity, previous: ds.cooltool.metrics.HomeAssistantEntity?) {
        val editor = graph.appearanceEditor
        editor.begin()
        val draft = editor.state.value.draft ?: return
        val sensor = draft.registry.customSensor(metric) ?: return
        val fields = ds.cooltool.custom.CustomFields.from(sensor, draft.ranges[metric]).withHomeAssistant(ref, entity) { word ->
            ds.cooltool.custom.suggestedStateRes(word)?.let(::getString) ?: word
        }
        val (definition, range) = try { fields.build() } catch (_: IllegalArgumentException) {
            Timber.w("Chosen Home Assistant entity did not make a valid sensor")
            return
        }
        val icon = draft.sensorIcons[metric]
        val oldRef = sensor.binding?.location?.let(ds.cooltool.metrics.HomeAssistantEntityRef::parse)
        val suggested = previous?.takeIf { oldRef?.entityId == it.entityId }?.suggestIcon(oldRef?.attribute)
        val next = draft.withCustomDefinition(definition, range)
        editor.change(if (icon == null || icon == suggested) next.copy(sensorIcons = next.sensorIcons + (metric to entity.suggestIcon(ref.attribute)))
            else next)
        model.entityPickerOpen = false
    }

    /** Shell Link › Pair: Developer options with the Wireless debugging row highlighted. */
    private fun openWirelessDebugging() {
        val highlight = Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") }
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .putExtra(":settings:show_fragment_args", highlight)
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { Timber.w("Developer options are unavailable") }
    }

    /** Shell Link › Developer options: About phone, where Build number is tapped seven times. */
    private fun openAboutPhone() {
        try { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
        catch (_: ActivityNotFoundException) { Timber.w("About phone is unavailable") }
    }

    /** Starts the panel; without overlay access asks for it first and starts once it is granted. */
    private fun startOrAsk() {
        if (OverlayAccess.check(this).granted) {
            model.permissionStep = PermissionStep.Idle
            startPanel()
            return
        }
        model.permissionStep = PermissionStep.InSettings
        lifecycleScope.launch { finishOverlayRequest(requester.request(Access.Overlay)) }
    }
}

private fun statusMessage(panel: PanelState, permission: PermissionStep): Int = when (panel) {
    PanelState.Off, PanelState.PermissionRequired -> when (permission) {
        PermissionStep.InSettings -> R.string.status_wait_permission
        PermissionStep.SettingsUnavailable -> R.string.status_no_settings
        PermissionStep.NotGranted -> R.string.status_permission
        PermissionStep.Idle -> if (panel == PanelState.Off) R.string.status_off else R.string.status_permission
    }
    PanelState.Starting -> R.string.status_starting
    PanelState.Attached -> R.string.status_attached
    PanelState.Suspended -> R.string.status_suspended
    PanelState.Stopping -> R.string.status_stopping
    PanelState.StartFailed -> R.string.status_failed
}

/** Debug-only launch extra; see MainActivity.distributeColorsForDebug. */
private const val DebugDistributeColors = "distributeColors"
