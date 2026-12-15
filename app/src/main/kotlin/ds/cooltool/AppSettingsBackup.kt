package ds.cooltool

import android.content.Context
import ds.cooltool.designsystem.SectionStates
import ds.cooltool.designsystem.SwatchPalette
import ds.cooltool.engine.AppSettingsStore
import ds.cooltool.homeassistant.HomeAssistantConnection
import ds.cooltool.metrics.AppSettings
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.shelllink.ShellLink

/**
 * The settings files outside profiles, as a backup carries them. The Home Assistant token, Shell
 * Link pairing, Hide status bar (system state) and the data usage start stay on this device.
 * Restoring Run on startup or Hide CoolTool notifications starts nothing and requests no access.
 */
internal class AppSettingsBackup(
    context: Context,
    private val sensorListOrder: SensorListOrder,
    private val runOnStartup: RunOnStartup,
    private val notificationAutoDismiss: NotificationAutoDismiss,
    private val shellLink: ShellLink,
    private val homeAssistant: HomeAssistantConnection,
) : AppSettingsStore {
    private val app = context.applicationContext

    override fun read() = AppSettings(
        sensorOrder = sensorListOrder.builtIn.value.filter(::knownSensor).distinct(),
        swatches = SwatchPalette.load(app),
        hideCoolToolNotifications = notificationAutoDismiss.enabled.value,
        runOnStartup = runOnStartup.enabled.value,
        shellLinkAutoReconnect = shellLink.state.value.autostart,
        homeAssistantAddress = homeAssistant.settings.value.address,
        sections = SectionStates.all(app),
    )

    override suspend fun write(settings: AppSettings) {
        sensorListOrder.setBuiltIn(settings.sensorOrder.filter(::knownSensor))
        SwatchPalette.save(app, settings.swatches)
        notificationAutoDismiss.set(settings.hideCoolToolNotifications)
        runOnStartup.set(settings.runOnStartup)
        shellLink.setAutostart(settings.shellLinkAutoReconnect)
        homeAssistant.setAddress(settings.homeAssistantAddress)
        SectionStates.replaceAll(app, settings.sections)
    }

    /** A newer build's sensor this one does not know is skipped, as in profiles. */
    private fun knownSensor(key: String) = PanelMetric.entries.any { it.storageKey == key }
}
