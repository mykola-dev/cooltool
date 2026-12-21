package ds.cooltool

import androidx.compose.ui.res.stringResource
import ds.cooltool.panel.withPanelFace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import ds.cooltool.access.runtime.LocalAccess
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.metrics.*
import ds.cooltool.panel.panelReading
import ds.cooltool.panel.PanelGauge
import ds.cooltool.panel.family
import ds.cooltool.designsystem.*
import kotlin.math.roundToInt

@Composable
internal fun PanelLayoutEditor(
    draft: PanelAppearance, snapshot: State<PanelSnapshot>, enabled: Boolean, change: (PanelAppearance) -> Unit,
) {
    LayoutMetricStrip(draft, snapshot, gauge = true, enabled, change)
    SettingsSectionDivider()
    LayoutMetricStrip(draft, snapshot, gauge = false, enabled, change)
    SettingsSectionDivider()
    PanelChartControls(draft, enabled, change)
    SettingsSectionDivider()
    SettingsSectionHeader(stringResource(R.string.gauges_position))
    ds.cooltool.cockpit.component.CtSegmented(GaugePlacementSegments, draft.gaugePlacement,
        { change(draft.copy(gaugePlacement = it)) }, stringResource(R.string.gauges_position), fill = true, iconOnly = true, enabled = enabled)
    SettingsSectionDivider()
    PanelMeasurementControls(draft, enabled, change)
}

private val GaugePlacementSegments @Composable get() = listOf(
    ds.cooltool.cockpit.component.CtSegment(GaugePlacement.Left, stringResource(R.string.align_left), ds.cooltool.cockpit.icon.CockpitIcon.GaugesLeft),
    ds.cooltool.cockpit.component.CtSegment(GaugePlacement.Top, stringResource(R.string.align_top), ds.cooltool.cockpit.icon.CockpitIcon.GaugesTop),
    ds.cooltool.cockpit.component.CtSegment(GaugePlacement.Bottom, stringResource(R.string.align_bottom), ds.cooltool.cockpit.icon.CockpitIcon.GaugesBottom),
    ds.cooltool.cockpit.component.CtSegment(GaugePlacement.Right, stringResource(R.string.align_right), ds.cooltool.cockpit.icon.CockpitIcon.GaugesRight),
)

private val GaugeOrientationSegments @Composable get() = listOf(
    ds.cooltool.cockpit.component.CtSegment(GaugeOrientation.Vertical, stringResource(R.string.orientation_vertical), ds.cooltool.cockpit.icon.CockpitIcon.Columns),
    ds.cooltool.cockpit.component.CtSegment(GaugeOrientation.Horizontal, stringResource(R.string.orientation_horizontal), ds.cooltool.cockpit.icon.CockpitIcon.Rows),
)

/** Editor card of a horizontal gauge: caption slot and bar, at the constructor's 1.5x scale. */
/** Gauge cards in both orientations are one rectangle turned a quarter: 48 × 104 dp and 104 × 48 dp. */
private val GaugeTileLength = 104.dp
private val HorizontalGaugeTile = DpSize(GaugeTileLength, SettingsGeometry.gaugeTileWidth)
/** Extra room between a full bar's end and the card edge. */
private val GaugeEndGap = 2.dp

/** Bar thickness of editor gauge cards in both orientations (drawn at 1.5×). */
private const val EditorGaugeThicknessDp = 16f

/** Gauge bar width; an unset width is [DefaultGaugeWidthDp]. */
@Composable
internal fun GaugeWidthControl(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    SettingVernier(stringResource(R.string.gauge_width), draft.globalGaugeWidth,
        GaugeWidthRange, enabled, default = AppearanceDefaults.globalGaugeWidth,
        icon = if (draft.gaugeOrientation == GaugeOrientation.Horizontal) ds.cooltool.cockpit.icon.CockpitIcon.Height
            else ds.cooltool.cockpit.icon.CockpitIcon.Width) { change(draft.copy(gaugeWidthDp = it)) }
}

/** Gauge bar length, caption excluded: the wheel's first detent is Auto, then [GaugeLengthRange]. */
@Composable
internal fun GaugeLengthControl(draft: PanelAppearance, enabled: Boolean, change: (PanelAppearance) -> Unit) {
    val auto = GaugeLengthRange.first - 1
    val value = draft.gaugeLengthDp ?: auto
    var preview by remember(value) { mutableIntStateOf(value) }
    val autoText = stringResource(R.string.value_auto)
    ds.cooltool.cockpit.component.vernier.Vernier(preview.toFloat(), { preview = it.roundToInt() }, stringResource(R.string.gauge_length),
        range = ds.cooltool.cockpit.component.vernier.VernierRange(auto.toFloat(), GaugeLengthRange.last.toFloat()),
        default = auto.toFloat(), unit = "dp",
        formatter = { v -> v.roundToInt().let { if (it == auto) autoText else "${it}dp" } },
        speed = 2f, enabled = enabled, rangeLabel = "$autoText – ${GaugeLengthRange.last}dp",
        onValueChangeFinished = {
            if (preview != value) change(draft.copy(gaugeLengthDp = preview.takeIf { it != auto }))
        },
        icon = if (draft.gaugeOrientation == GaugeOrientation.Horizontal) ds.cooltool.cockpit.icon.CockpitIcon.Width
            else ds.cooltool.cockpit.icon.CockpitIcon.Height)
}

@Composable
private fun LayoutMetricStrip(
    draft: PanelAppearance, snapshot: State<PanelSnapshot>, gauge: Boolean, enabled: Boolean,
    change: (PanelAppearance) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val selected = if (gauge) draft.gauges else draft.visibleMetrics
    val grid = remember(gauge, selected, draft.order, if (gauge) draft.gaugeRows else draft.labelRows) {
        EditorGrid(draft.rows(gauge))
    }
    val rows = grid.rows
    val title = stringResource(if (gauge) R.string.gauges else R.string.labels)
    val choose = stringResource(if (gauge) R.string.choose_gauges else R.string.choose_labels)
    val density = LocalDensity.current
    val columnScale = with(density) {
        ColumnEditorScale(12.sp.toPx(), draft.textSp.sp.toPx(), 2 * SettingsGeometry.cardPadding.value)
    }
    // Match the panel's letter spacing at the same scale as the glyphs, including
    // Android's nonlinear accessibility font scaling.
    val letterSpacing = MaterialTheme.typography.labelMedium.letterSpacing.takeIf { it.isSp } ?: 0.sp
    val textStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp,
        fontFamily = draft.font.family(),
        fontWeight = if (draft.font == PanelFont.System) MaterialTheme.typography.labelMedium.fontWeight
            else androidx.compose.ui.text.font.FontWeight.Normal,
        letterSpacing = with(density) { (letterSpacing.toPx() * columnScale.ratio).toSp() }).withPanelFace(draft)
    val context = LocalContext.current
    val access = LocalAccess.current
    fun toggle(metric: PanelMetric, include: Boolean) {
        if (!enabled) return
        var next = if (gauge) draft.withGauge(metric, include)
            else draft.withVisibility(metric, include)
        // Re-enabling a remembered card must preserve inheritance as well as explicit colors.
        if (include && metric !in draft.visibleMetrics && metric !in draft.gauges) {
            next = next.withInitialSensorColor(metric,
                SwatchPalette.load(context).filter { it shr 24 == 0xFFL }.randomOrNull())
        }
        change(next)
        // Adding a sensor to the panel asks for what it needs, like switching it on.
        if (include) access?.requestFor?.invoke(metric)
    }
    val header = @Composable { slots: CardRowsHeader -> FlightHeader {
        SettingsSectionHeader(title, count = selected.size, center = if (!gauge) null else {
            {
                ds.cooltool.cockpit.component.CtSegmented(GaugeOrientationSegments, draft.gaugeOrientation,
                    { change(draft.copy(gaugeOrientation = it)) }, stringResource(R.string.gauge_orientation),
                    small = true, iconOnly = true, enabled = enabled)
            }
        }) {
            if (!gauge) SpaceSource(slots.spaceSource, enabled)
            // One fixed slot: the add action becomes the trash while a card is held.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (slots.dragging) slots.trash()
                else AddSectionAction(choose, enabled) { choosing = true }
            }
        }
    } }
    val editor = @Composable { horizontal: Boolean ->
    val look = remember(draft, gauge, horizontal) { draft.cardAppearance(gauge, horizontal) }
    if (gauge && horizontal) {
        val captions = editorCaptionWidths(look, snapshot, rows)
        MetricCardColumns(rows, enabled, title, HorizontalGaugeTile, remove = { toggle(it, false) },
            header = header, commit = { change(draft.withRows(true, it)) }) { metric ->
            val slot = grid[metric]
            FlightCard(metric, true, slot.order, grid.size, metric in draft.disabledMetrics) {
                LayoutMetricCard(draft, look, grid, snapshot, metric, true, true, null,
                    captions.getOrNull(slot.row) ?: 0.dp, textStyle, enabled, change) { toggle(metric, false) }
            }
        }
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MetricCardRows(rows, enabled, title, rowGap = SettingsGeometry.cardGap,
            columnWidth = if (gauge) null else { index ->
                columnScale.editorWidth(draft.labelColumnWidth(index).toFloat()).dp
            },
            columnWidthRange = columnScale.editorRange,
            columnResizeStepDp = columnScale.resizeStepDp,
            resizeColumn = { index, width ->
                change(draft.withLabelColumnWidth(index, columnScale.panelWidth(width).roundToInt()))
            },
            cells = draft::labelCells,
            moveSpace = if (gauge) null else { from, to ->
                var next = draft
                if (to == null || (draft.labelSpaces[to] ?: 0) < MaxLabelSpaces) {
                    if (from != null) next = next.withLabelSpaces(from, next.labelCells(from) - 2)
                    if (to != null) next = next.withLabelSpaces(to, next.labelCells(to))
                    change(next)
                }
            },
            canRemove = true, remove = { toggle(it, false) },
            header = header,
            liftTilt = if (gauge) -2f else -1.5f,
            commit = { change(draft.withRows(gauge, it)) }) { metric, width ->
            val card = @Composable {
                LayoutMetricCard(draft, look, grid, snapshot, metric, gauge, false, if (gauge) null else width, 0.dp,
                    textStyle, enabled, change) {
                    toggle(metric, false)
                }
            }
            if (gauge) FlightCard(metric, false, grid[metric].order, grid.size, metric in draft.disabledMetrics, card)
            else card()
        }
    }
    }
    if (gauge) GaugeOrientationTransition(draft.gaugeOrientation == GaugeOrientation.Horizontal) { editor(it) }
    else editor(false)
    // Clear all turns into Undo until the chooser closes or another box is toggled.
    var beforeClear by remember { mutableStateOf<PanelAppearance?>(null) }
    LaunchedEffect(choosing) { if (!choosing) beforeClear = null }
    if (choosing) ds.cooltool.cockpit.component.CtDialog(
        onDismissRequest = { choosing = false }, title = title,
        actions = {
            val undo = beforeClear
            if (undo != null) ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_undo),
                { beforeClear = null; change(undo) },
                style = ds.cooltool.cockpit.component.CtButtonStyle.Borderless,
                shape = ds.cooltool.cockpit.component.CtButtonShape.Pill, enabled = enabled)
            else ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_clear_all), {
                beforeClear = draft
                change(selected.fold(draft) { next, metric ->
                    if (gauge) next.withGauge(metric, false) else next.withVisibility(metric, false)
                })
            }, style = ds.cooltool.cockpit.component.CtButtonStyle.Borderless,
                shape = ds.cooltool.cockpit.component.CtButtonShape.Pill,
                enabled = enabled && selected.isNotEmpty())
            Spacer(Modifier.weight(1f))
            ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_done), { choosing = false },
                style = ds.cooltool.cockpit.component.CtButtonStyle.Accent,
                shape = ds.cooltool.cockpit.component.CtButtonShape.Pill)
        },
    ) {
        val words = ds.cooltool.panel.readingWords()
        val eligible = remember(draft.registry, gauge) {
            draft.listedSensors.filter { !gauge || supportsPlot(it, draft.registry) }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            items(eligible, key = { it.storageKey }) { metric ->
                // Checked = the card is on this layout, whether or not its sensor is switched on.
                val checked = metric in selected
                ds.cooltool.cockpit.component.CtCheckboxRow(words.title(metric, draft.registry), checked,
                    { beforeClear = null; toggle(metric, it) }, enabled = enabled)
            }
        }
    }
}

/** A small empty card to drag into a label row: a Space cell for the card on its left. */
@Composable
private fun SpaceSource(modifier: Modifier, enabled: Boolean) {
    val spaceCard = stringResource(R.string.space_card)
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        val c = ds.cooltool.cockpit.theme.Cockpit.colors
        // Lighter than the cards so the palette source stands out in the header.
        Box(modifier.size(32.dp, 24.dp).alpha(if (enabled) 1f else .4f).constructorCard()
            .drawBehind {
                val corner = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                drawRoundRect(c.fg2.copy(alpha = .22f), cornerRadius = corner)
                val stroke = 1.dp.toPx()
                drawRoundRect(c.fg3, androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke), corner,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            }
            .semantics { contentDescription = spaceCard })
    }
}

/** Placement in the saved grid, independent of the temporary drag preview. */
internal class EditorGrid(val rows: List<List<PanelMetric>>) {
    data class Slot(val row: Int, val index: Int, val order: Int)
    private val slots = buildMap {
        rows.forEachIndexed { row, metrics ->
            metrics.forEachIndexed { index, metric -> put(metric, Slot(row, index, size)) }
        }
    }
    val size get() = slots.size
    // A lifted copy may outlive the removal of its source.
    operator fun get(metric: PanelMetric) = slots[metric] ?: Slot(-1, 0, -1)
}

internal fun PanelAppearance.cardAppearance(gauge: Boolean, horizontal: Boolean): PanelAppearance {
    if (!gauge) return if (textOutlineDp == 0f) this else copy(textOutlineDp = 0f)
    return copy(
        textOutlineDp = 0f, gaugeWidths = emptyMap(), gaugeWidthDp = EditorGaugeThicknessDp,
        gaugeHeightDp = if (horizontal) gaugeHeightDp else 48,
        gaugeLengthDp = if (horizontal) gaugeLengthDp else null,
        gaugeCaption = if (gaugeCaption == GaugeCaption.None) GaugeCaption.Text else gaugeCaption,
    )
}

/** Measure each column once in the same density as its cards. */
@Composable
private fun editorCaptionWidths(
    look: PanelAppearance, snapshot: State<PanelSnapshot>, rows: List<List<PanelMetric>>,
): List<Dp> {
    val density = LocalDensity.current
    val scaled = remember(density) { Density(density.density * 1.5f, density.fontScale) }
    val fonts = LocalFontFamilyResolver.current
    val direction = LocalLayoutDirection.current
    val measurer = remember(scaled, fonts, direction) { TextMeasurer(fonts, scaled, direction) }
    return rows.map { column ->
        with(scaled) { ds.cooltool.panel.horizontalCaptionPixels(look, snapshot, column, scaled, measurer).toDp() }
    }
}

@Composable
private fun LayoutMetricCard(
    draft: PanelAppearance, look: PanelAppearance, grid: EditorGrid,
    snapshot: State<PanelSnapshot>, metric: PanelMetric, gauge: Boolean,
    /** Which editor draws the card; during an orientation change both do. */
    horizontal: Boolean,
    labelWidth: Dp?,
    captionWidth: Dp,
    textStyle: androidx.compose.ui.text.TextStyle,
    enabled: Boolean, change: (PanelAppearance) -> Unit, remove: () -> Unit,
) {
    val rows = grid.rows
    val sensorOff = stringResource(R.string.card_sensor_off)
    val television = ds.cooltool.cockpit.theme.isTelevision
    val reorder = stringResource(R.string.card_reorder)
    val (rowIndex, index) = grid[metric]
    var menu by remember { mutableStateOf(false) }
    var columnEditor by remember { mutableStateOf(false) }
    val openSensor = LocalOpenSensorSettings.current
    Box {
        // Text cards retain 48 dp height without a Material minimum width
        // overriding their proportional Columns geometry.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides
            if (gauge) LocalMinimumInteractiveComponentSize.current else 0.dp) {
        // An off sensor dims its content; the card surface stays opaque so a lifted
        // copy gets the same accent ring and tint as an active card.
        val lifted = LocalCardLift.current != CardLift.None
        val contentAlpha = if (metric in draft.disabledMetrics && lifted) .5f else 1f
        val surfaceOutside = ds.cooltool.designsystem.LocalCardSurfaceOutside.current
        Box(Modifier.alpha(if (metric in draft.disabledMetrics && !lifted && !surfaceOutside) .4f else 1f)
            .then(if (surfaceOutside) Modifier else Modifier.constructorCard())
            .clip(ds.cooltool.cockpit.theme.Cockpit.shapes.regular)
            .clickable(enabled = enabled, role = Role.Button) {
                if (television) menu = true else openSensor(metric, if (gauge) SensorDetailPage.Gauge else SensorDetailPage.Label)
            }
            .semantics {
                if (metric in draft.disabledMetrics) stateDescription = sensorOff
                customActions = listOf(CustomAccessibilityAction(reorder) { menu = true; true })
            }) {
            if (gauge && horizontal) {
                Box(Modifier.size(HorizontalGaugeTile).alpha(contentAlpha).padding(SettingsGeometry.cardPadding)
                    .padding(end = GaugeEndGap),
                    contentAlignment = Alignment.Center) {
                    val density = LocalDensity.current
                    val scaled = Density(density.density * 1.5f, density.fontScale)
                    CompositionLocalProvider(LocalDensity provides scaled) {
                        PanelGauge(snapshot, look, metric, Modifier.fillMaxWidth(), stretch = true, horizontal = true,
                            captionWidth = if (captionWidth > 0.dp) captionWidth + 1.dp else 0.dp, track = ds.cooltool.panel.SettingsGaugeTrack)
                    }
                }
            } else if (gauge) {
                Box(Modifier.size(SettingsGeometry.gaugeTileWidth, GaugeTileLength).alpha(contentAlpha)
                    .padding(SettingsGeometry.cardPadding).padding(top = GaugeEndGap),
                    contentAlignment = Alignment.Center) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density * 1.5f, density.fontScale)) {
                        PanelGauge(snapshot, look, metric, Modifier.fillMaxHeight(), captionTopPadding = 3.dp, stretch = true,
                            track = ds.cooltool.panel.SettingsGaugeTrack)
                    }
                }
            } else {
                val words = ds.cooltool.panel.readingWords()
                Box((labelWidth?.let { Modifier.width(it) } ?: Modifier.wrapContentWidth()).alpha(contentAlpha)
                      .height(48.dp).padding(SettingsGeometry.cardPadding), contentAlignment = Alignment.Center) {
                val sample = snapshot.panelReading(metric)
                val textModifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = ds.cooltool.panel.spokenLabel(metric, sample, draft, words)
                }
                val textColor = Color(draft.sensorArgb(metric, sample))
                ds.cooltool.panel.SensorLabelText(metric, sample, look, words, textColor, textStyle, textModifier,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        }
        ds.cooltool.cockpit.component.CtMenu(menu, { menu = false }) {
            if (television) ds.cooltool.cockpit.component.CtMenuItem(stringResource(R.string.tv_sensor_settings), {
                menu = false; openSensor(metric, if (gauge) SensorDetailPage.Gauge else SensorDetailPage.Label)
            })
            fun move(row: Int, position: Int) {
                change(draft.moveCard(metric, gauge, row, position)); menu = false
            }
            val item = @Composable { text: String, on: Boolean, action: () -> Unit ->
                ds.cooltool.cockpit.component.CtMenuItem(text, action, enabled = on)
            }
            item(stringResource(R.string.move_earlier), enabled && index > 0) { move(rowIndex, index - 1) }
            item(stringResource(R.string.move_later), enabled && index < rows.getOrNull(rowIndex).orEmpty().lastIndex) { move(rowIndex, index + 2) }
            val columns = gauge && horizontal
            item(stringResource(if (columns) R.string.move_previous_column else R.string.move_previous_row), enabled && rowIndex > 0) { move(rowIndex - 1, rows[rowIndex - 1].size) }
            item(stringResource(when {
                rowIndex != rows.lastIndex -> if (columns) R.string.move_next_column else R.string.move_next_row
                else -> if (columns) R.string.move_new_column else R.string.move_new_row
            }),
                enabled && (rows.size > 1 || rows.firstOrNull().orEmpty().size > 1)) { move(rowIndex + 1, 0) }
            if (television && !gauge) {
                item(stringResource(R.string.tv_column_width), enabled) { menu = false; columnEditor = true }
                val spaces = draft.labelSpaces[metric] ?: 0
                item(stringResource(R.string.tv_add_space), enabled && spaces < MaxLabelSpaces) {
                    change(draft.withLabelSpaces(metric, spaces + 1)); menu = false
                }
                item(stringResource(R.string.tv_remove_space), enabled && spaces > 0) {
                    change(draft.withLabelSpaces(metric, spaces - 1)); menu = false
                }
            }
            ds.cooltool.cockpit.component.CtMenuItem(stringResource(R.string.card_remove, ds.cooltool.panel.readingWords().title(metric, draft.registry)), { remove(); menu = false },
                icon = ds.cooltool.cockpit.icon.CockpitIcon.Trash, enabled = enabled, critical = true)
        }
        if (columnEditor && !gauge) ds.cooltool.cockpit.component.CtDialog(
            { columnEditor = false }, stringResource(R.string.tv_column_width),
            actions = {
                ds.cooltool.cockpit.component.CtButton(stringResource(R.string.action_done), { columnEditor = false })
            },
        ) {
            val start = rows.getOrNull(rowIndex).orEmpty().take(index).sumOf(draft::labelCells)
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                repeat(draft.labelCells(metric)) { offset ->
                    val column = start + offset
                    ds.cooltool.cockpit.component.vernier.Vernier(draft.labelColumnWidth(column).toFloat(),
                        { change(draft.withLabelColumnWidth(column, it.roundToInt())) },
                        stringResource(R.string.column_resize, column + 1), unit = "dp", enabled = enabled,
                        range = ds.cooltool.cockpit.component.vernier.VernierRange(
                            LabelColumnWidthRange.first.toFloat(), LabelColumnWidthRange.last.toFloat()))
                }
            }
        }
    }
}
