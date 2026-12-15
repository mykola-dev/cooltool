package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.designsystem.BouncingOverflowText
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SampleState
import ds.cooltool.metrics.hasReading
import ds.cooltool.metrics.sensorArgb
import ds.cooltool.metrics.supportsPlot
import ds.cooltool.panel.PanelGauge
import ds.cooltool.panel.sensorLabel
import ds.cooltool.panel.spokenLabel
import ds.cooltool.panel.ReadingWords
import ds.cooltool.panel.readingWords

/** Where a sensor appears on the panel; shared by the Sensors list and the detail hero. */
@Composable
internal fun sensorPresentation(label: Boolean, gauge: Boolean, chart: Boolean = false) = buildList {
    if (label) add(stringResource(R.string.place_label))
    if (gauge) add(stringResource(R.string.place_gauge))
    if (chart) add(stringResource(R.string.place_chart))
}.joinToString(", ").ifEmpty { stringResource(R.string.not_in_layout) }

/** The brief reason of a reading that failed; null for every other state. */
internal fun failureBrief(reading: MetricSample) =
    reading.brief.takeIf { reading.state == SampleState.Unavailable || reading.state == SampleState.PermissionRequired }

/** Status text for a reading without a displayable value; never a plausible-looking number. */
@androidx.annotation.StringRes
internal fun sampleStateRes(state: SampleState) = when (state) {
    SampleState.Waiting -> R.string.state_waiting
    SampleState.Ready, SampleState.Stale -> R.string.state_no_value
    SampleState.Unavailable -> R.string.value_unavailable
    SampleState.PermissionRequired -> R.string.state_permission_needed
}

/** What the sensor page's top bar says without a value: the brief reason of a failure, else the state. */
@Composable
internal fun sampleStatusText(reading: MetricSample, words: ReadingWords) =
    failureBrief(reading)?.let(words::brief) ?: stringResource(sampleStateRes(reading.state))

/**
 * The top bar's note beside the title while a sensor's fresh reading is late; its value shows as usual.
 * Without a value there is nothing stale to show: "No value" stands alone.
 */
internal fun showsStale(reading: MetricSample, on: Boolean = true) =
    on && reading.state == SampleState.Stale && reading.value != null

/**
 * Live sensor header for the sensor page's top bar, so the reading stays visible while
 * scrolling: the gauge with its caption and the label as the panel draws them (template, inline
 * icon, sensor color), under the sensor's name. Never a plausible-looking zero.
 */
@Composable
internal fun SensorToolbarHeader(metric: PanelMetric, reading: MetricSample, draft: PanelAppearance, modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    val words = readingWords()
    val on = metric !in draft.disabledMetrics
    val hasValue = on && reading.value != null && reading.state.hasReading
    val loading = on && reading.state == SampleState.Waiting
    val valueStyle = Cockpit.type.vernierValue
    val measurer = rememberTextMeasurer()
    val valueHeight = with(LocalDensity.current) {
        remember(measurer, valueStyle) { measurer.measure("0", valueStyle.style).size.height }.toDp()
    }
    val title = words.title(metric, draft.registry)
    val spoken = if (!on) stringResource(R.string.named_off, title) else if (hasValue) spokenLabel(metric, reading, draft, words)
        else stringResource(R.string.named_status, title, sampleStatusText(reading, words))
    val stale = stringResource(R.string.state_stale).takeIf { showsStale(reading, on) }
    val off = stringResource(R.string.value_off)
    ds.cooltool.cockpit.component.CtReadoutLoadingGroup(active = loading) {
    Row(
        // The gauge spans the title and value, so its caption lines up with the value's bottom.
        modifier.height(IntrinsicSize.Min).padding(start = 4.dp, top = 6.dp, bottom = 6.dp)
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = buildString {
                    append(spoken)
                    stale?.let { append(". ", it) }
                    if (!on) append(". ", off)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (supportsPlot(metric, draft.registry)) {
            // The text outline belongs to the live panel only.
            PanelGauge(rememberUpdatedState(sensorSnapshot(metric, reading.takeIf { on } ?: MetricSample())),
                draft.copy(textOutlineDp = 0f), metric,
                Modifier.fillMaxHeight().clearAndSetSemantics {}, stretch = true, track = ds.cooltool.panel.SettingsGaugeTrack)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CtText(title, Cockpit.type.label, color = c.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                stale?.let {
                    Spacer(Modifier.width(8.dp))
                    CtText(it, Cockpit.type.secondary, color = c.fg3, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
                }
            }
            Box(Modifier.fillMaxWidth().height(valueHeight), contentAlignment = Alignment.CenterStart) {
            if (hasValue) {
                val color = Color(draft.sensorArgb(metric, reading)).copy(alpha = 1f)
                val style = Cockpit.type.vernierValue.style
                val (text, inline) = sensorLabel(metric, reading, draft.copy(textOutlineDp = 0f), words, color, style, .75f)
                BouncingOverflowText(text, color, style, Modifier.clearAndSetSemantics {}, inline)
            } else if (loading) ds.cooltool.cockpit.component.CtReadoutLoading(style = valueStyle,
                modifier = Modifier.clearAndSetSemantics {})
            else BouncingOverflowText(if (on) sampleStatusText(reading, words) else off,
                c.fg2, Cockpit.type.bodyStrong.style)
            }
        }
    }
    }
}
