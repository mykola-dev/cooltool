package ds.cooltool

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import ds.cooltool.cockpit.component.CtDropdown
import ds.cooltool.cockpit.component.CtOption
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.cockpit.component.CtSwitchRow
import ds.cooltool.cockpit.component.CtSubheader
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.designsystem.CollapsibleSettingsSection
import ds.cooltool.designsystem.ColorSettingRow
import ds.cooltool.designsystem.SettingsSectionDivider
import ds.cooltool.designsystem.SettingsSectionHeader
import ds.cooltool.metrics.*
import ds.cooltool.panel.family

/** Visual treatment; card arrangement and measurements live in Layout. */
@Composable
internal fun PanelStyleControls(
    draft: PanelAppearance, enabled: Boolean,
    change: (PanelAppearance) -> Unit,
) {
    SettingsSectionHeader(stringResource(R.string.style_typography))
    CtDropdown(stringResource(R.string.style_font), draft.font, PanelFont.entries.map { CtOption(it, it.label(), fontFamily = it.family()) },
        { change(draft.copy(font = it)) }, enabled = enabled)
    PanelFontStyleSwitch(draft, enabled, change)
    SettingVernier(stringResource(R.string.style_text_size), draft.textSp, 1..64, enabled, default = AppearanceDefaults.textSp,
        unit = "sp", live = true, icon = CockpitIcon.Label) { change(draft.copy(textSp = it)) }
    SettingVernier(stringResource(R.string.style_text_outline), draft.textOutlineDp, 0..MaxTextOutlineDp.toInt(), enabled,
        default = AppearanceDefaults.textOutlineDp, live = true, icon = CockpitIcon.TextOutline, step = TextOutlineStepDp) {
        // Fifth-unit steps: snap to k / 5 so stored values stay exact.
        change(draft.copy(textOutlineDp = (it * 5).roundToInt() / 5f))
    }
    ColorSettingRow(stringResource(R.string.style_outline_color), draft.textOutlineArgb, DefaultTextOutlineArgb, enabled && draft.textOutlineDp > 0f,
        icon = CockpitIcon.Palette) { change(draft.copy(textOutlineArgb = it)) }
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.gauges))
    CtSubheader(stringResource(R.string.style_gauge_captions))
    CtSegmented(listOf(
        CtSegment(GaugeCaption.None, stringResource(R.string.value_none), CockpitIcon.Minus),
        CtSegment(GaugeCaption.Text, stringResource(R.string.caption_text), CockpitIcon.Label),
        CtSegment(GaugeCaption.Icon, stringResource(R.string.caption_icon), CockpitIcon.Gauge),
    ), draft.gaugeCaption, { change(draft.copy(gaugeCaption = it)) }, stringResource(R.string.style_gauge_captions), fill = true, enabled = enabled)
    CtSwitchRow(stringResource(R.string.style_match_gauge_color), draft.colorGaugeCaptions, { change(draft.copy(colorGaugeCaptions = it)) },
        enabled = enabled && draft.gaugeCaption != GaugeCaption.None)
    SettingVernier(stringResource(R.string.style_corner_radius), draft.cornerRadiusDp, 0..48, enabled,
        default = AppearanceDefaults.cornerRadiusDp, live = true, icon = CockpitIcon.Corner) {
        change(draft.copy(cornerRadiusDp = it))
    }
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.charts))
    SettingVernier(stringResource(R.string.chart_bar_width), draft.chartBarWidthDp, 1..12, enabled,
        default = AppearanceDefaults.chartBarWidthDp, live = true, icon = CockpitIcon.Width, minimum = MinChartBarWidthDp) {
        change(draft.copy(chartBarWidthDp = it))
    }
    SettingVernier(stringResource(R.string.chart_opacity), draft.chartOpacityPercent, 0..100, enabled,
        default = DefaultChartOpacityPercent, unit = "%", live = true, step = 5, icon = CockpitIcon.Opacity) {
        change(draft.copy(chartOpacityPercent = it))
    }
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.style_panel))
    PanelBackgroundColorControl(draft, enabled, change)
    SettingVernier(stringResource(R.string.style_opacity), draft.opacityPercent, 0..100, enabled,
        default = AppearanceDefaults.opacityPercent, unit = "%", live = true,
        help = stringResource(R.string.style_opacity_help), icon = CockpitIcon.Opacity) { change(draft.copy(opacityPercent = it)) }
    CtSwitchRow(stringResource(R.string.style_pass_touches), draft.bypassTouches, { change(draft.copy(bypassTouches = it)) },
        enabled = enabled, help = stringResource(R.string.style_pass_touches_help))
}

/** Panel text style: Normal, Bold, Italic or Italic bold, each letter shown in its own style. */
@Composable
private fun PanelFontStyleSwitch(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val bold = TextStyle(fontWeight = FontWeight.Black)
    val italic = TextStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
    CtSubheader(stringResource(R.string.style_text_style))
    CtSegmented(listOf(
        CtSegment(false to false, "T", labelStyle = TextStyle(fontWeight = FontWeight.Normal), spokenLabel = stringResource(R.string.text_normal)),
        CtSegment(true to false, "B", labelStyle = bold, spokenLabel = stringResource(R.string.text_bold)),
        CtSegment(false to true, "I", labelStyle = italic, spokenLabel = stringResource(R.string.text_italic)),
        CtSegment(true to true, "IB", labelStyle = italic.merge(bold), spokenLabel = stringResource(R.string.text_italic_bold)),
    ), draft.fontBold to draft.fontItalic, { (b, i) -> change(draft.copy(fontBold = b, fontItalic = i)) },
        stringResource(R.string.style_text_style), fill = true, enabled = enabled)
    Spacer(Modifier.height(12.dp))
}

/** Default sensor colors; lives on Sensors › General next to the measurement defaults. */
@Composable
internal fun SensorDefaultControls(
    draft: PanelAppearance, enabled: Boolean,
    change: (PanelAppearance) -> Unit,
) {
    SettingsSectionHeader(stringResource(R.string.style_default_colors))
    ColorSettingRow(stringResource(R.string.style_sensor_color), draft.palette.text, DefaultSensorArgb, enabled, icon = CockpitIcon.Palette) {
        change(draft.copy(palette = draft.palette.copy(text = it)))
    }
    ColorSettingRow(stringResource(R.string.style_alert_color), draft.palette.alert, DefaultAlertArgb, enabled, icon = CockpitIcon.Alert) {
        change(draft.copy(palette = draft.palette.copy(alert = it)))
    }
}

/** Sizes and gaps of the panel's blocks, under the card editors on Layout. */
@Composable
internal fun PanelMeasurementControls(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    CollapsibleSettingsSection("layout.measurements", stringResource(R.string.measurements)) {
        // Text, then gauges, then chart, then the whole panel.
        SettingVernier(stringResource(R.string.text_padding_horizontal), draft.textBlockPaddingDp, 0..24, enabled,
            default = AppearanceDefaults.textBlockPaddingDp, live = true, icon = CockpitIcon.Spacing) {
            change(draft.withTextPadding(it, draft.textBlockVerticalPaddingDp))
        }
        SettingVernier(stringResource(R.string.text_padding_vertical), draft.textBlockVerticalPaddingDp, 0..24, enabled,
            default = AppearanceDefaults.textBlockVerticalPaddingDp, live = true, icon = CockpitIcon.SpacingVertical) {
            change(draft.withTextPadding(draft.textBlockPaddingDp, it))
        }
        SettingVernier(stringResource(R.string.text_spacing_vertical), draft.textSpacingDp, 0..24, enabled,
            default = AppearanceDefaults.textSpacingDp, live = true, icon = CockpitIcon.SpacingVertical) { change(draft.copy(textSpacingDp = it)) }
        SettingVernier(stringResource(R.string.icon_spacing), draft.iconSpacingPercent, 0..MaxIconSpacingPercent, enabled,
            default = AppearanceDefaults.iconSpacingPercent, unit = "%", live = true, step = 5, icon = CockpitIcon.Spacing) {
            change(draft.copy(iconSpacingPercent = it))
        }
        GaugeWidthControl(draft, enabled, change)
        GaugeLengthControl(draft, enabled, change)
        SettingVernier(stringResource(R.string.gauge_spacing), draft.gaugeSpacingDp,
            0..16, enabled, default = AppearanceDefaults.gaugeSpacingDp, icon = CockpitIcon.Spacing) { change(draft.copy(gaugeSpacingDp = it)) }
        SettingVernier(stringResource(R.string.chart_gap), draft.chartGapDp, 0..MaxChartGapDp.toInt(), enabled,
            default = AppearanceDefaults.chartGapDp, live = true, icon = CockpitIcon.Spacing, minimum = 0f) {
            change(draft.copy(chartGapDp = it))
        }
        PanelLayoutControls(draft, enabled, change)
    }
}
