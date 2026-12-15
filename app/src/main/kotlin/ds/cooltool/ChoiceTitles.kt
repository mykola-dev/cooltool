package ds.cooltool

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ds.cooltool.metrics.DataDirection
import ds.cooltool.metrics.EqualizerSource
import ds.cooltool.metrics.NetworkChannel
import ds.cooltool.metrics.NotificationCount
import ds.cooltool.metrics.NotificationKind
import ds.cooltool.metrics.PanelFont

/** Settings choices from core, in the app's language; core keeps only stable keys and English titles. */
@Composable
internal fun NetworkChannel.label() = stringResource(when (this) {
    NetworkChannel.All -> R.string.network_channel_all
    NetworkChannel.Mobile -> R.string.network_channel_mobile
    NetworkChannel.WiFi -> R.string.network_channel_wifi
})

@Composable
internal fun DataDirection.label() = stringResource(when (this) {
    DataDirection.Total -> R.string.data_direction_total
    DataDirection.Download -> R.string.data_direction_download
    DataDirection.Upload -> R.string.data_direction_upload
})

@Composable
internal fun NotificationCount.label() = stringResource(when (this) {
    NotificationCount.Notifications -> R.string.notification_count_notifications
    NotificationCount.Apps -> R.string.notification_count_apps
})

@Composable
internal fun NotificationKind.label() = stringResource(when (this) {
    NotificationKind.Media -> R.string.notification_kind_media
    NotificationKind.Calls -> R.string.notification_kind_calls
    NotificationKind.Navigation -> R.string.notification_kind_navigation
    NotificationKind.Progress -> R.string.notification_kind_progress
})

@Composable
internal fun EqualizerSource.label() = stringResource(when (this) {
    EqualizerSource.Playback -> R.string.equalizer_source_playback
    EqualizerSource.Microphone -> R.string.equalizer_source_microphone
    EqualizerSource.PlaybackAlt -> R.string.equalizer_source_playback_alt
})

/** Font names are names; only the system choice is a phrase. */
@Composable
internal fun PanelFont.label() = if (this == PanelFont.System) stringResource(R.string.panel_font_system) else title

/** A measurement settings failure (the Load error has its own box with Retry). */
@get:androidx.annotation.StringRes
internal val ds.cooltool.engine.SamplingError.res: Int get() = when (this) {
    ds.cooltool.engine.SamplingError.Load -> R.string.measurement_not_loaded
    ds.cooltool.engine.SamplingError.Save -> R.string.measurement_not_saved
    ds.cooltool.engine.SamplingError.Conflict -> R.string.profile_changed_elsewhere
}

/** The confirmation toast after an import or export. */
@get:androidx.annotation.StringRes
internal val ds.cooltool.engine.ProfilesMessage.res: Int get() = when (this) {
    ds.cooltool.engine.ProfilesMessage.Imported -> R.string.profiles_imported
    ds.cooltool.engine.ProfilesMessage.Exported -> R.string.profiles_exported
}

internal val ds.cooltool.engine.BackupMessage.res: Int get() = when (this) {
    ds.cooltool.engine.BackupMessage.Saved -> R.string.backup_saved
    ds.cooltool.engine.BackupMessage.Restored -> R.string.backup_restored
}
