package ds.cooltool

import androidx.lifecycle.SavedStateHandle
import ds.cooltool.metrics.PanelMetric
import org.junit.Assert.*
import org.junit.Test

class HomeViewModelTest {
    @Test fun unknownRouteAndInvalidSensorKeysFallBackSafely() {
        val model = HomeViewModel(SavedStateHandle(mapOf(
            "settingsTab" to "Obsolete", "sensorMetric" to "custom_broken",
        )))
        assertEquals(SettingsTab.Panel, model.tab)
        assertNull(model.sensorMetric)
        assertEquals(PermissionStep.Idle, model.permissionStep)
    }

    @Test fun restoresOpaqueSensorAndRouteWithoutReplayingNavigationOrAudioConsent() {
        val saved = SavedStateHandle()
        val sensor = PanelMetric.newCustom()
        HomeViewModel(saved).apply {
            tab = SettingsTab.Sensors
            sensorMetric = sensor
            entityPickerOpen = true
            requestedSensorsPage = SensorsPage.Defaults
            playbackConsentStopRevision = 17
        }
        val restored = HomeViewModel(saved)
        assertEquals(SettingsTab.Sensors, restored.tab)
        assertEquals(sensor, restored.sensorMetric)
        assertTrue(restored.entityPickerOpen)
        assertNull(restored.requestedSensorsPage)
        assertNull(restored.playbackConsentStopRevision)
        assertNull(restored.pendingPlaybackConsent)
        restored.sensorMetric = null
        assertNull(HomeViewModel(saved).sensorMetric)
    }

    @Test fun backupPageAndPendingOverlayRequestSurviveRecreation() {
        val saved = SavedStateHandle()
        HomeViewModel(saved).apply {
            profilesOpen = true
            profilesPage = 1
            permissionStep = PermissionStep.InSettings
        }
        val restored = HomeViewModel(saved)
        assertTrue(restored.profilesOpen)
        assertEquals(1, restored.profilesPage)
        assertEquals(PermissionStep.InSettings, restored.permission.value)
    }
}
