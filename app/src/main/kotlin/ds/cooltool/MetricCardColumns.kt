package ds.cooltool

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.designsystem.*
import ds.cooltool.metrics.PanelMetric
import kotlin.math.roundToInt

private data class ColumnDrag(
    val metric: PanelMetric, val pointer: Offset, val pickup: Offset, val size: Size,
    val original: List<List<PanelMetric>>, val preview: List<List<PanelMetric>>, val hovered: Boolean,
) {
    val center get() = pointer - pickup + Offset(size.width / 2, size.height / 2)
}

private class ColumnLanding(val active: ColumnDrag, val target: Offset, val removing: Boolean) {
    val progress = Animatable(0f)
}

/**
 * The transposed card editor of horizontal gauges: each stored row is a column of equal cards,
 * columns left to right. A long press lifts a card; it goes to the column under it at the height
 * it is dropped, into a new column after the last one, or to the header trash.
 */
@Composable
internal fun MetricCardColumns(
    columns: List<List<PanelMetric>>, enabled: Boolean, title: String,
    tileSize: androidx.compose.ui.unit.DpSize,
    remove: (PanelMetric) -> Unit,
    header: @Composable (CardRowsHeader) -> Unit,
    commit: (List<List<PanelMetric>>) -> Unit,
    tile: @Composable (PanelMetric) -> Unit,
) {
    val columnBounds = remember { mutableMapOf<Int, LayoutCoordinates>() }
    val cardBounds = remember { mutableMapOf<PanelMetric, LayoutCoordinates>() }
    val cardPositions = remember { mutableMapOf<Any, Offset>() }
    var trashBounds by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var drag by remember { mutableStateOf<ColumnDrag?>(null) }
    var landing by remember { mutableStateOf<ColumnLanding?>(null) }
    val latestColumns by rememberUpdatedState(columns)
    val latestCommit by rememberUpdatedState(commit)
    val latestRemove by rememberUpdatedState(remove)
    val latestEnabled by rememberUpdatedState(enabled)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val edge = with(density) { 24.dp.toPx() }
    val trashPadding = with(density) { CardTrashHitPadding.toPx() }
    LaunchedEffect(enabled, columns) {
        if (!enabled || drag?.original?.let { it != columns } == true) drag = null
        if (!enabled || landing?.active?.original?.let { it != columns } == true) landing = null
    }
    LaunchedEffect(landing) {
        val pending = landing ?: return@LaunchedEffect
        pending.progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
        if (latestEnabled && latestColumns == pending.active.original) {
            if (pending.removing) latestRemove(pending.active.metric)
            else pending.active.preview.filter { it.isNotEmpty() }.takeIf { it != pending.active.original }
                ?.let(latestCommit)
        }
        landing = null
    }
    fun overTrash(active: ColumnDrag) =
        isOverCardTrash(active.pointer, trashBounds?.takeIf { it.isAttached }?.boundsInRoot(), trashPadding)
    /** The column nearest the card's center; its place is the cards above that center. */
    fun relocate(active: ColumnDrag): ColumnDrag {
        if (overTrash(active)) return active.copy(hovered = false)
        val region = coordinates?.takeIf { it.isAttached }?.boundsInRoot() ?: return active
        if (!region.contains(active.center)) return active.copy(hovered = false)
        val x = active.center.x
        val target = columnBounds.entries.filter { it.value.isAttached && it.key in active.preview.indices }
            .map { it.key to it.value.boundsInRoot() }
            .minByOrNull { (_, bounds) -> if (x < bounds.left) bounds.left - x else if (x > bounds.right) x - bounds.right else 0f }
            ?.first ?: return active.copy(hovered = false)
        val others = active.preview[target].filter { it != active.metric }
        val index = others.count { metric ->
            cardBounds[metric]?.takeIf { it.isAttached }?.boundsInRoot()?.center?.y?.let { it < active.center.y } == true
        }
        val current = active.preview.indexOfFirst { active.metric in it }
        if (current == target && active.preview[target].indexOf(active.metric) == index)
            return active.copy(hovered = true)
        return active.copy(preview = reorderCardPreview(active.preview, active.metric, target, index), hovered = true)
    }
    val relocateLatest by rememberUpdatedState(::relocate)
    LaunchedEffect(drag != null) {
        while (drag != null) {
            withFrameNanos { }
            val active = drag ?: break
            val bounds = coordinates?.takeIf { it.isAttached }?.boundsInRoot() ?: break
            val step = when {
                active.center.x < bounds.left + edge -> -edge / 5
                active.center.x > bounds.right - edge -> edge / 5
                else -> 0f
            }
            if (step != 0f && scroll.scrollBy(step) != 0f) drag = drag?.let(relocateLatest)
        }
    }
    val preview = (drag ?: landing?.active)?.preview ?: columns
    // While a card is held, the preview ends in an empty column: a drop there makes a new column.
    val shown = preview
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
                if (landing != null) return@awaitEachGesture
                val point = coordinates?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                val hit = cardBounds.entries.firstOrNull { it.value.isAttached && it.value.boundsInRoot().contains(point) }
                    ?: return@awaitEachGesture
                if (latestColumns.none { hit.key in it }) return@awaitEachGesture
                val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val pointer = coordinates?.takeIf { it.isAttached }?.localToRoot(press.position) ?: return@awaitEachGesture
                val origin = hit.value.positionInRoot()
                val size = Size(hit.value.size.width.toFloat(), hit.value.size.height.toFloat())
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                drag = ColumnDrag(hit.key, pointer, pointer - origin, size, latestColumns,
                    latestColumns + listOf(emptyList()), true)
                var completed = false
                try {
                    while (true) {
                        // Claim the drag before the horizontal scroll or pager can.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == press.id } ?: break
                        if (!change.pressed) { completed = true; change.consume(); break }
                        if (event.changes.count { it.pressed } != 1) break
                        change.consume()
                        val moved = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position) ?: continue
                        drag = drag?.let { relocateLatest(it.copy(pointer = moved)) }
                    }
                } finally {
                    val active = drag
                    drag = null
                    if (completed && active != null && active.original == latestColumns) {
                        landing = if (overTrash(active)) ColumnLanding(active, active.pointer - active.pickup, true)
                        else if (active.hovered) ColumnLanding(active,
                            cardBounds[active.metric]?.takeIf { it.isAttached }?.positionInRoot()
                                ?: (active.pointer - active.pickup), false)
                        else null
                    }
                }
            }
        }) {
        Column {
            header(CardRowsHeader(drag != null, trash = {
                ConstructorDropZone(true, drag?.let(::overTrash) == true, enabled,
                    Modifier.size(48.dp).onGloballyPositioned { trashBounds = it })
            }, spaceSource = Modifier))
            Box(Modifier.fillMaxWidth().nestedScroll(HorizontalRowScrollBoundary)
                .horizontalScrollEdgeShading(scroll, Cockpit.colors.bg).horizontalScroll(scroll)) {
                Row(horizontalArrangement = Arrangement.spacedBy(SettingsGeometry.cardGap)) {
                    shown.forEachIndexed { index, cards ->
                        DisposableEffect(index) { onDispose { columnBounds.remove(index) } }
                        Column(Modifier.width(tileSize.width).onGloballyPositioned { columnBounds[index] = it }
                            .semantics { contentDescription = "$title column ${index + 1}" },
                            verticalArrangement = Arrangement.spacedBy(SettingsGeometry.cardGap)) {
                            if (cards.isEmpty()) ConstructorDropZone(false, drag != null, enabled, Modifier.size(tileSize))
                            cards.forEach { metric ->
                                key(metric.storageKey) {
                                    DisposableEffect(metric) { onDispose { cardBounds.remove(metric) } }
                                    AnimatedConstructorCard(Modifier.onGloballyPositioned { cardBounds[metric] = it },
                                        memory = cardPositions, id = metric) {
                                        if ((drag ?: landing?.active)?.metric == metric) CardGhost(tileSize.width, tileSize.height)
                                        else tile(metric)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val lift by animateFloatAsState(if (drag != null) 1f else 0f,
            if (drag != null) Cockpit.motion.medium(CockpitMotion.EaseSpring) else Cockpit.motion.tween(180),
            label = "card lift")
        val removing = drag?.let(::overTrash) == true || landing?.removing == true
        (drag ?: landing?.active)?.let { active ->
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
                    tile(active.metric)
                }
            }
        }
    }
    }
}
