package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ds.cooltool.cockpit.component.vernier.Vernier
import ds.cooltool.cockpit.component.vernier.VernierRange
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SensorRegistry
import kotlin.math.roundToInt

/** A new profile's appearance: the Vernier reset target for panel settings. */
internal val AppearanceDefaults = PanelAppearance.fresh()

/**
 * Integer Vernier that edits immediately ([live]) or keeps pointer-rate changes local
 * and commits once motion settles (window-resizing dimensions).
 */
@Composable
internal fun SettingVernier(
    title: String, value: Int, range: IntRange, enabled: Boolean,
    default: Int? = null, unit: String = "dp", zeroLabel: String? = null, help: String? = null,
    live: Boolean = false, speed: Float = 1f, step: Int = 1, icon: ds.cooltool.cockpit.icon.CockpitIcon? = null,
    commit: (Int) -> Unit,
) {
    var preview by remember(value) { mutableIntStateOf(value) }
    val formatter: ((Float) -> String)? = zeroLabel?.let { zero ->
        { v: Float -> v.roundToInt().let { if (it == 0) zero else "$it$unit" } }
    }
    Vernier(
        preview.toFloat(),
        { v -> preview = v.roundToInt(); if (live) commit(preview) },
        title,
        range = VernierRange(range.first.toFloat(), range.last.toFloat()),
        step = step.toFloat(),
        default = default?.toFloat(), unit = unit, formatter = formatter,
        help = help, enabled = enabled, speed = speed,
        rangeLabel = "${range.first} – ${range.last}" + if (unit.isNotEmpty()) unit else "",
        onValueChangeFinished = { if (!live && preview != value) commit(preview) },
        icon = icon,
    )
}

/** Half-unit Vernier for visual dimensions; values remain fractional through persistence. */
@Composable
internal fun SettingVernier(
    title: String, value: Float, range: IntRange, enabled: Boolean,
    default: Float? = null, unit: String = "dp", live: Boolean = false,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null,
    /** Lower bound below [range]'s first whole value, e.g. a half unit. */
    minimum: Float = range.first.toFloat(),
    step: Float = .5f,
    commit: (Float) -> Unit,
) {
    var preview by remember(value) { androidx.compose.runtime.mutableFloatStateOf(value) }
    Vernier(preview, { preview = it; if (live) commit(it) }, title,
        range = VernierRange(minimum, range.last.toFloat()), step = step,
        default = default, unit = unit, enabled = enabled, icon = icon,
        onValueChangeFinished = { if (!live && preview != value) commit(preview) })
}

@Composable
internal fun PanelLayoutControls(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    SettingVernier(
        stringResource(R.string.panel_width), draft.widthDp, 0..600, enabled,
        default = AppearanceDefaults.widthDp, zeroLabel = stringResource(R.string.value_auto), speed = 2f, step = 5, icon = ds.cooltool.cockpit.icon.CockpitIcon.Width,
    ) { change(draft.copy(widthDp = it)) }
    SettingVernier(
        stringResource(R.string.panel_height), draft.minimumHeightDp, 0..600, enabled,
        default = 0, zeroLabel = stringResource(R.string.value_auto), speed = 2f, step = 5, icon = ds.cooltool.cockpit.icon.CockpitIcon.Height,
    ) { change(draft.copy(minimumHeightDp = it)) }
}


