package ds.cooltool

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.designsystem.*
import ds.cooltool.metrics.*
import kotlin.math.roundToInt

/** A lane lifted by a long press: where the finger is and where the lanes would land. */
private data class LaneDrag(
    val source: ChartSource, val pointer: Offset, val pickup: Offset, val size: Size,
    val original: List<ChartLane>, val preview: List<ChartLane>,
)

private class LaneLanding(val active: LaneDrag, val target: Offset, val removing: Boolean) {
    val progress = Animatable(0f)
}

/** Header slots owned by the lane row: its trash replaces the add action while a lane is held. */
internal class LaneRowHeader(val dragging: Boolean, val trash: @Composable () -> Unit)

/** No lane is narrower than this share of the chart while resizing. */
private const val MinLaneShare = .1f

/**
 * The chart lanes as constructor cards in one full-width row, each as wide as its weight. A tap
 * selects a lane; a second tap opens its sensor's settings. A long press lifts a lane to reorder
 * or drop on the trash; a long press on the gap between two lanes moves width between them.
 */
@Composable
internal fun ChartLaneCards(
    draft: PanelAppearance, selected: Int, enabled: Boolean, canRemove: Boolean,
    select: (Int) -> Unit, change: (PanelAppearance) -> Unit,
    header: @Composable (LaneRowHeader) -> Unit,
) {
    val lanes = draft.charts
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val laneBounds = remember { mutableMapOf<ChartSource, LayoutCoordinates>() }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var trashBounds by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var drag by remember { mutableStateOf<LaneDrag?>(null) }
    var landing by remember { mutableStateOf<LaneLanding?>(null) }
    var resizing by remember { mutableStateOf<Int?>(null) }
    var rowWidth by remember { mutableIntStateOf(0) }
    val handlePressed = remember { booleanArrayOf(false) }
    val latestLanes by rememberUpdatedState(lanes)
    val latestDraft by rememberUpdatedState(draft)
    val latestChange by rememberUpdatedState(change)
    val latestSelect by rememberUpdatedState(select)
    val latestCanRemove by rememberUpdatedState(canRemove)
    val latestEnabled by rememberUpdatedState(enabled)
    val trashPadding = with(density) { CardTrashHitPadding.toPx() }
    fun overTrash(pointer: Offset) = isOverCardTrash(pointer,
        trashBounds?.takeIf { it.isAttached }?.boundsInRoot(), trashPadding)
    LaunchedEffect(enabled, lanes) {
        if (!enabled || drag?.original?.let { it != lanes } == true) drag = null
        if (!enabled || landing?.active?.original?.let { it != lanes } == true) landing = null
    }
    LaunchedEffect(landing) {
        val pending = landing ?: return@LaunchedEffect
        pending.progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
        val current = latestDraft
        if (latestEnabled && current.charts == pending.active.original) {
            val from = current.charts.indexOfFirst { it.source == pending.active.source }
            if (pending.removing) {
                if (latestCanRemove) {
                    latestChange(current.withChartRemoved(from))
                    latestSelect((from - 1).coerceAtLeast(0))
                }
            } else {
                val to = pending.active.preview.indexOfFirst { it.source == pending.active.source }
                if (to != from) latestChange(current.withChartMoved(from, to))
                latestSelect(to)
            }
        }
        landing = null
    }
    /** Lanes in [order] with [moving] inserted where the dragged card's center falls. */
    fun relocate(active: LaneDrag): LaneDrag {
        if (overTrash(active.pointer)) return active
        val center = (active.pointer - active.pickup).x + active.size.width / 2
        val others = active.original.filter { it.source != active.source }
        val index = others.count { lane ->
            laneBounds[lane.source]?.takeIf { it.isAttached }?.boundsInRoot()?.center?.x?.let { it < center } == true
        }
        val moving = active.original.first { it.source == active.source }
        return active.copy(preview = others.toMutableList().also { it.add(index, moving) })
    }
    val preview = (drag ?: landing?.active)?.preview ?: lanes
    val gap = SettingsGeometry.cardGap
    val gapPx = with(density) { gap.roundToPx() }
    val total = preview.sumOf { it.weight }.coerceAtLeast(1)
    val usable = (rowWidth - gapPx * (preview.size - 1)).coerceAtLeast(0)
    fun laneWidthPx(lane: ChartLane) = usable * lane.weight / total.toFloat()
    val resizeLabel = stringResource(R.string.chart_widen) to stringResource(R.string.chart_narrow)
    val words = ds.cooltool.panel.readingWords()
    val equalizerTitle = stringResource(R.string.sensor_audio)
    fun title(lane: ChartLane) = lane.metric?.let { words.title(it, draft.registry) } ?: equalizerTitle
    val moveEarlier = stringResource(R.string.move_earlier)
    val moveLater = stringResource(R.string.move_later)
    val removeLabel = stringResource(R.string.action_delete)
    val selectLabel = stringResource(R.string.chart_select)
    val sensorOff = stringResource(R.string.card_sensor_off)
    val sensorSettingsLabel = stringResource(R.string.tv_sensor_settings)
    val openSensor = LocalOpenSensorSettings.current
    val rule = Cockpit.colors.accent
    // Same quick long press as the label and gauge editors (half the system timeout).
    val configuration = LocalViewConfiguration.current
    val quickDrag = remember(configuration) {
        object : ViewConfiguration by configuration {
            override val longPressTimeoutMillis = configuration.longPressTimeoutMillis / 2
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides quickDrag) {
    Box(Modifier.fillMaxWidth()
        .onGloballyPositioned { coordinates = it }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (landing != null || resizing != null || handlePressed[0]) return@awaitEachGesture
                val point = coordinates?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                val hit = laneBounds.entries.firstOrNull { it.value.isAttached && it.value.boundsInRoot().contains(point) }
                    ?: return@awaitEachGesture
                val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                if (handlePressed[0]) return@awaitEachGesture
                val pointer = coordinates?.takeIf { it.isAttached }?.localToRoot(press.position) ?: return@awaitEachGesture
                val origin = hit.value.positionInRoot()
                val size = Size(hit.value.size.width.toFloat(), hit.value.size.height.toFloat())
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                latestSelect(latestLanes.indexOfFirst { it.source == hit.key })
                drag = LaneDrag(hit.key, pointer, pointer - origin, size, latestLanes, latestLanes)
                var completed = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == press.id } ?: break
                        if (!change.pressed) { completed = true; change.consume(); break }
                        if (event.changes.count { it.pressed } != 1) break
                        change.consume()
                        val moved = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position) ?: continue
                        drag = drag?.let { relocate(it.copy(pointer = moved)) }
                    }
                } finally {
                    val active = drag
                    drag = null
                    if (completed && active != null && active.original == latestLanes) {
                        landing = if (overTrash(active.pointer)) {
                            if (latestCanRemove) LaneLanding(active, active.pointer - active.pickup, removing = true) else null
                        } else LaneLanding(active,
                            laneBounds[active.source]?.takeIf { it.isAttached }?.positionInRoot()
                                ?: (active.pointer - active.pickup), removing = false)
                    }
                }
            }
        }) {
        Column {
            header(LaneRowHeader(drag != null) {
                ConstructorDropZone(true, drag?.let { overTrash(it.pointer) } == true, enabled && canRemove,
                    Modifier.size(48.dp).onGloballyPositioned { trashBounds = it })
            })
            if (preview.isNotEmpty()) Box(Modifier.fillMaxWidth().height(SettingsGeometry.labelHeight)
                .onSizeChanged { rowWidth = it.width }
                .drawWithContent {
                    drawContent()
                    val index = resizing ?: return@drawWithContent
                    val x = preview.take(index + 1).sumOf { laneWidthPx(it).toDouble() }.toFloat() +
                        gapPx * index + gapPx / 2f
                    drawLine(rule, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    preview.forEachIndexed { index, lane ->
                        key(lane.source) {
                            val held = (drag ?: landing?.active)?.source == lane.source
                            DisposableEffect(lane.source) { onDispose { laneBounds.remove(lane.source) } }
                            AnimatedConstructorCard(Modifier.weight(lane.weight.toFloat()).fillMaxHeight()
                                .onGloballyPositioned { laneBounds[lane.source] = it }, animate = resizing == null) {
                                if (held) with(density) {
                                    CardGhost(laneWidthPx(lane).toDp(), SettingsGeometry.labelHeight)
                                } else LaneCard(draft, lane, title(lane), selected = index == selected && drag == null,
                                    Modifier.fillMaxSize()
                                        // A tap selects; a second tap on the selected sensor lane opens its settings.
                                        .clickable(enabled, onClickLabel = if (index == selected)
                                            sensorSettingsLabel else selectLabel, role = Role.Button) {
                                            if (index == selected) openSensor(lane.sensor, SensorDetailPage.Appearance) else select(index)
                                        }
                                        .semantics {
                                            this.selected = index == selected
                                            if (lane.sensor in draft.disabledMetrics) stateDescription = sensorOff
                                            customActions = buildList {
                                                if (index > 0) add(CustomAccessibilityAction(moveEarlier) {
                                                    change(draft.withChartMoved(index, index - 1)); select(index - 1); true
                                                })
                                                if (index < lanes.lastIndex) add(CustomAccessibilityAction(moveLater) {
                                                    change(draft.withChartMoved(index, index + 1)); select(index + 1); true
                                                })
                                                if (canRemove) add(CustomAccessibilityAction(removeLabel) {
                                                    change(draft.withChartRemoved(index)); select((index - 1).coerceAtLeast(0)); true
                                                })
                                            }
                                        })
                            }
                        }
                    }
                }
                if (enabled && drag == null && landing == null && preview.size > 1 && rowWidth > 0) {
                    var end = 0f
                    preview.dropLast(1).forEachIndexed { index, lane ->
                        end += laneWidthPx(lane)
                        val boundary = end + gapPx * index + gapPx / 2f
                        val pair = lane.weight + preview[index + 1].weight
                        val pairWidth = laneWidthPx(lane) + laneWidthPx(preview[index + 1])
                        val minimum = with(density) { (usable * MinLaneShare).toDp().value }
                        val maximum = with(density) { pairWidth.toDp().value } - minimum
                        key(index) {
                            ColumnResizeHandle(index, with(density) { laneWidthPx(lane).toDp() },
                                resizing = { resizing = if (it) index else null },
                                resizeColumn = { i, width ->
                                    val share = with(density) { width.dp.toPx() } / pairWidth
                                    val left = (pair * share).roundToInt().coerceIn(1, pair - 1)
                                    val charts = latestLanes.toMutableList()
                                    if (charts.getOrNull(i + 1) != null) {
                                        charts[i] = charts[i].copy(weight = left)
                                        charts[i + 1] = charts[i + 1].copy(weight = pair - left)
                                        latestChange(latestDraft.copy(charts = charts))
                                    }
                                },
                                widthRange = minimum..maximum.coerceAtLeast(minimum),
                                resizeStepDp = 4f,
                                pressed = { handlePressed[0] = it },
                                labels = ResizeLabels(stringResource(R.string.chart_resize, index + 1),
                                    resizeLabel.first, resizeLabel.second),
                                modifier = Modifier.offset {
                                    IntOffset((boundary - (SettingsGeometry.columnResizeTouchWidth / 2).toPx()).roundToInt(), 0)
                                })
                        }
                    }
                }
            }
        }
        val lift by animateFloatAsState(if (drag != null) 1f else 0f,
            if (drag != null) Cockpit.motion.medium(CockpitMotion.EaseSpring) else Cockpit.motion.tween(180),
            label = "lane lift")
        val removing = drag?.let { overTrash(it.pointer) } == true || landing?.removing == true
        (drag ?: landing?.active)?.let { active ->
            val lane = active.original.firstOrNull { it.source == active.source } ?: return@let
            Box(Modifier.offset {
                val start = active.pointer - active.pickup
                val target = landing?.target ?: start
                val progress = landing?.progress?.value ?: 0f
                val position = start + (target - start) * progress -
                    (coordinates?.takeIf { it.isAttached }?.localToRoot(Offset.Zero) ?: Offset.Zero)
                IntOffset(position.x.roundToInt(), position.y.roundToInt())
            }.graphicsLayer {
                val scale = if (landing?.removing == true) 1f - (landing?.progress?.value ?: 0f) else 1f
                scaleX = scale * (1f + .06f * lift)
                scaleY = scale * (1f + .06f * lift)
                rotationZ = -1.5f * lift
                alpha = scale
            }.zIndex(1f)) {
                CompositionLocalProvider(LocalCardLift provides if (removing) CardLift.Removing else CardLift.Lifted) {
                    with(density) {
                        LaneCard(draft, lane, title(lane), selected = false,
                            Modifier.size(active.size.width.toDp(), active.size.height.toDp()))
                    }
                }
            }
        }
    }
    }
}

/** One lane's card: a still sample of its chart in the lane's color, and its source's name. */
@Composable
private fun LaneCard(draft: PanelAppearance, lane: ChartLane, title: String, selected: Boolean, modifier: Modifier) {
    val c = Cockpit.colors
    val color = Color(draft.chartArgb(lane.source))
    val signed = lane.metric?.let { metric ->
        draft.ranges[metric]?.let { it.minimum < 0 && it.maximum > 0 } ?: (metric == PanelMetric.BatteryCurrent)
    } == true
    val bars = remember(lane.source, signed) { SampleChart(lane.source, signed) }
    // An off sensor dims its lane like its label and gauge cards; the selection ring stays bright.
    val off = lane.sensor in draft.disabledMetrics
    Box(modifier) {
        Box(Modifier.matchParentSize().alpha(if (off) .4f else 1f).constructorCard().clipToBounds()) {
        Canvas(Modifier.fillMaxSize().padding(SettingsGeometry.cardPadding)) {
            val width = draft.chartBarWidth(lane.source).dp.toPx().coerceAtLeast(1f)
            val step = width + 1f
            val count = (size.width / step).toInt()
            val gradient = ds.cooltool.panel.plotGradient(color, size.height)
            val base = if (signed) size.height / 2 else size.height
            for (i in 0 until count) {
                val value = bars.value(i, count)
                val x = size.width - (count - i) * step + width / 2
                val top = if (signed) base - value * size.height / 2 else base - value * size.height
                drawLine(gradient, Offset(x, base), Offset(x, top), strokeWidth = width)
            }
            if (signed) drawLine(color, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
        }
        BouncingOverflowText(title, c.fg, Cockpit.type.label.style.copy(fontSize = 12.sp, lineHeight = 16.sp),
            Modifier.align(Alignment.TopStart).padding(horizontal = 6.dp, vertical = 3.dp))
        }
        if (selected) Box(Modifier.matchParentSize().drawWithContent {
            val s = 2.dp.toPx()
            drawRoundRect(c.accent, Offset(s / 2, s / 2), Size(size.width - s, size.height - s),
                CornerRadius(4.dp.toPx()), style = Stroke(s))
        })
    }
}
