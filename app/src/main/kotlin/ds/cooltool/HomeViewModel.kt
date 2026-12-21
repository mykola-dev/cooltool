package ds.cooltool

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import ds.cooltool.metrics.PanelMetric

internal enum class PermissionStep { Idle, InSettings, NotGranted, SettingsUnavailable }

internal data class PendingPlaybackConsent(val resultCode: Int, val data: Intent, val stopRevision: Int)

internal class HomeViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    // Survives rotation only; a result delivered after process death cannot restart capture.
    var playbackConsentStopRevision: Int? = null
    var pendingPlaybackConsent by mutableStateOf<PendingPlaybackConsent?>(null)
    private var selectedTab by mutableStateOf(
        savedState.get<String>("settingsTab")?.let { name -> SettingsTab.entries.find { it.name == name } }
            ?: SettingsTab.Panel,
    )
    var tab: SettingsTab
        get() = selectedTab
        set(value) { selectedTab = value; savedState["settingsTab"] = value.name }
    private var shownProfilesPage by mutableStateOf(savedState.get<Int>("profilesPage") ?: 0)
    /** Profiles › Profiles (0) or Backup (1). */
    var profilesPage: Int
        get() = shownProfilesPage
        set(value) { shownProfilesPage = value; savedState["profilesPage"] = value }
    private var showProfiles by mutableStateOf(savedState.get<Boolean>("profilesOpen") ?: false)
    var profilesOpen: Boolean
        get() = showProfiles
        set(value) { showProfiles = value; savedState["profilesOpen"] = value }
    private var selectedSensor by mutableStateOf(
        savedState.get<String>("sensorMetric")?.let { id -> runCatching { PanelMetric.fromStorageKey(id) }.getOrNull() },
    )
    var sensorMetric: PanelMetric?
        get() = selectedSensor
        set(value) { selectedSensor = value; savedState["sensorMetric"] = value?.storageKey }
    var sensorPage by mutableStateOf(SensorDetailPage.General)
    val permission = savedState.getStateFlow("overlayPermissionStep", PermissionStep.Idle)
    var permissionStep: PermissionStep
        get() = permission.value
        set(value) { savedState["overlayPermissionStep"] = value }
    /** Set when another screen sends the user to a Sensors page; the Sensors screen shows it once and clears it. */
    var requestedSensorsPage by mutableStateOf<SensorsPage?>(null)
    private var showShellLink by mutableStateOf(savedState.get<Boolean>("shellLinkOpen") ?: false)
    var shellLinkOpen: Boolean
        get() = showShellLink
        set(value) { showShellLink = value; savedState["shellLinkOpen"] = value }
    private var showHomeAssistant by mutableStateOf(savedState.get<Boolean>("homeAssistantOpen") ?: false)
    /** Advanced › Home Assistant: the server and token. */
    var homeAssistantOpen: Boolean
        get() = showHomeAssistant
        set(value) { showHomeAssistant = value; savedState["homeAssistantOpen"] = value }
    private var showEntityPicker by mutableStateOf(savedState.get<Boolean>("entityPickerOpen") ?: false)
    /** The Home Assistant entity chooser over the open custom sensor's page. */
    var entityPickerOpen: Boolean
        get() = showEntityPicker
        set(value) { showEntityPicker = value; savedState["entityPickerOpen"] = value }
}
