package ds.cooltool

import androidx.compose.ui.res.stringResource
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.engine.SamplingEditState
import ds.cooltool.engine.SamplingEditor
import ds.cooltool.metrics.DataDirection
import ds.cooltool.metrics.NetworkChannel
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.channelMetrics

/** The app-wide start of Data usage and the action that moves it to now (not part of any profile). */
internal class DataUsageControl(val sinceMillis: Long, val reset: () -> Unit)

internal val LocalDataUsage = compositionLocalOf<DataUsageControl?> { null }

/** The icon of each channel, reusing the connectivity glyphs: All is the network, Mobile the cellular bars. */
private fun NetworkChannel.icon() = when (this) {
    NetworkChannel.All -> CockpitIcon.Network
    NetworkChannel.Mobile -> CockpitIcon.Cellular
    NetworkChannel.WiFi -> CockpitIcon.Wifi
}

/**
 * The network sensors' source choices: Channel (Download, Upload and Data usage), Direction and the
 * Reset of Data usage. One control per known value, shared by all three sensors.
 */
@Composable
internal fun NetworkSourceControls(
    state: SamplingEditState, editor: SamplingEditor, metric: PanelMetric, enabled: Boolean,
) {
    val draft = state.draft ?: return
    if (metric !in channelMetrics) return
    CtSegmented(NetworkChannel.entries.map { CtSegment(it, it.label(), it.icon()) }, draft.network.channel(metric),
        { editor.change(draft.copy(network = draft.network.withChannel(metric, it))) },
        stringResource(R.string.network_channel), fill = true, enabled = enabled)
    if (metric != PanelMetric.DataUsage) return
    CtSegmented(DataDirection.entries.map { CtSegment(it, it.label()) }, draft.network.direction,
        { editor.change(draft.copy(network = draft.network.copy(direction = it))) },
        stringResource(R.string.network_direction), fill = true, enabled = enabled)
    val usage = LocalDataUsage.current ?: return
    val context = LocalContext.current
    val since = DateUtils.formatDateTime(context, usage.sinceMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
    CtText(stringResource(R.string.counting_since, since), Cockpit.type.secondary, color = Cockpit.colors.fg2)
    CtButton(stringResource(R.string.reset_counter), usage.reset, enabled = enabled, style = CtButtonStyle.Borderless,
        shape = CtButtonShape.Pill, icon = CockpitIcon.Reset)
}
