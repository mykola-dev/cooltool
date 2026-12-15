package ds.cooltool

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import ds.cooltool.designsystem.*
import kotlin.math.roundToInt

private data class CardDrag(
    val metric: PanelMetric, val pointer: Offset, val pickup: Offset, val size: Size,
    val original: List<List<PanelMetric>>, val preview: List<List<PanelMetric>>,
    val hoveredRow: Int?,
    val createdRow: CreatedRowTarget? = null,
) {
    val center get() = pointer - pickup + Offset(size.width / 2, size.height / 2)
}

/** A Space cell lifted from its card ([from]) or the palette (null), headed for [to] or the trash. */
private data class SpaceDrag(
    val pointer: Offset, val pickup: Offset, val size: Size,
    val from: PanelMetric?, val to: PanelMetric?, val overTrash: Boolean,
    val original: List<List<PanelMetric>>,
) {
    val center get() = pointer - pickup + Offset(size.width / 2, size.height / 2)
}

/** Header slots owned by the card region: its trash replaces the add action while a card is held. */
internal class CardRowsHeader(
    val dragging: Boolean, val trash: @Composable () -> Unit, val spaceSource: Modifier,
)

private class CardLanding(val active: CardDrag, val target: Offset, val removing: Boolean = false) {
    val progress = Animatable(0f)
}

/** Visual reorder is local until drop. A region-level pointer handler survives item/row moves. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MetricCardRows(
    rows: List<List<PanelMetric>>, enabled: Boolean, title: String,
    rowGap: Dp = 4.dp,
    /** Columns: the editor width of each grid column; null lays cards out by their own width. */
    columnWidth: ((Int) -> Dp)? = null,
    columnWidthRange: ClosedFloatingPointRange<Float> = 32f..600f,
    columnResizeStepDp: Float = 8f,
    resizeColumn: (Int, Float) -> Unit = { _, _ -> },
    /** Columns: grid cells of each card, its Space cells included. */
    cells: (PanelMetric) -> Int = { 1 },
    /** Columns: moves one Space cell from a card (null: a new one) to a card (null: removes it). */
    moveSpace: ((PanelMetric?, PanelMetric?) -> Unit)? = null,
    canRemove: Boolean = false,
    remove: (PanelMetric) -> Unit = {},
    header: @Composable (CardRowsHeader) -> Unit = {},
    liftTilt: Float = -1.5f,
    commit: (List<List<PanelMetric>>) -> Unit,
    /** The card and, in Columns, its width across its cells. */
    tile: @Composable (PanelMetric, Dp?) -> Unit,
) {
    val rowBounds = remember { mutableMapOf<Int, LayoutCoordinates>() }
    val cardBounds = remember { mutableMapOf<PanelMetric, LayoutCoordinates>() }
    // Last on-screen card positions, so a card that changes rows glides instead of jumping.
    val cardPositions = remember(columnWidth != null) { mutableMapOf<Any, Offset>() }
    val rowScrolls = remember { mutableMapOf<Int, LazyListState>() }
    // One offset AND one extent: shorter rows must not clamp the shared offset.
    val columnScroll = rememberScrollState()
    val columns = columnWidth != null
    val latestCells by rememberUpdatedState(cells)
    val latestMoveSpace by rememberUpdatedState(moveSpace)
    var spaceSourceBounds by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val latestColumns by rememberUpdatedState(columns)
    val latestRows by rememberUpdatedState(rows)
    val latestCommit by rememberUpdatedState(commit)
    val latestRemove by rememberUpdatedState(remove)
    val latestCanRemove by rememberUpdatedState(canRemove)
    var trashBounds by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var resizingColumn by remember { mutableStateOf<Int?>(null) }
    // Plain holder, read synchronously by the card-drag detector in the same pointer event.
    val handlePressed = remember { booleanArrayOf(false) }
    var resizingRow by remember { mutableStateOf<Int?>(null) }
    var drag by remember { mutableStateOf<CardDrag?>(null) }
    var spaceDrag by remember { mutableStateOf<SpaceDrag?>(null) }
    var landing by remember { mutableStateOf<CardLanding?>(null) }
    val latestEnabled by rememberUpdatedState(enabled)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val edge = with(density) { 24.dp.toPx() }
    val trashPadding = with(density) { CardTrashHitPadding.toPx() }
    fun overTrash(pointer: Offset) = isOverCardTrash(pointer,
        trashBounds?.takeIf { it.isAttached }?.boundsInRoot(), trashPadding)
    val resizeRule = ds.cooltool.cockpit.theme.Cockpit.colors.accent
    LaunchedEffect(enabled, rows) {
        if (!enabled || drag?.original?.let { it != rows } == true) drag = null
        if (!enabled || landing?.active?.original?.let { it != rows } == true) landing = null
        if (!enabled || spaceDrag?.original?.let { it != rows } == true) spaceDrag = null
    }
    LaunchedEffect(landing) {
        val pending = landing ?: return@LaunchedEffect
        pending.progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
        if (latestEnabled && latestRows == pending.active.original && pending.removing) {
            if (latestCanRemove) latestRemove(pending.active.metric)
        } else if (latestEnabled && latestRows == pending.active.original) {
            val result = pending.active.preview.filter { it.isNotEmpty() }
            if (result != pending.active.original) latestCommit(result)
        }
        landing = null
    }
    /**
     * The new-row target has no visible footer: it is the band just below the last row, one row
     * high, so the region grows only once a card is dragged there.
     */
    fun newRowEntry(original: List<List<PanelMetric>>): Rect? {
        val region = coordinates?.takeIf { it.isAttached }?.boundsInRoot() ?: return null
        val last = rowBounds[original.lastIndex]?.takeIf { it.isAttached }?.boundsInRoot() ?: return null
        return Rect(region.left, last.bottom, region.right, last.bottom + last.height + with(density) { rowGap.toPx() })
    }
    fun relocate(active: CardDrag, direction: Float): CardDrag {
        if (overTrash(active.pointer)) return active.copy(hoveredRow = null, createdRow = null)
        if (columns) {
            // Puzzle-style: the card under the dragged card's center trades places with it.
            val base = active.original + listOf(emptyList<PanelMetric>())
            val hit = cardBounds.entries.firstOrNull { (metric, bounds) ->
                metric != active.metric && bounds.isAttached && bounds.boundsInRoot().contains(active.center)
            }?.key
            if (hit != null) {
                val row = active.preview.indexOfFirst { hit in it }
                val col = active.preview[row].indexOf(hit)
                val ghostRow = active.preview.indexOfFirst { active.metric in it }
                // The hit card may itself be a swapped occupant; map its displayed slot back to the original.
                val target = if (row == ghostRow && col == active.preview[row].indexOf(active.metric)) null else row to col
                return if (target == null) active else active.copy(
                    preview = swapCardPreview(base, active.metric, target.first, target.second),
                    hoveredRow = target.first, createdRow = null)
            }
            val overGhost = cardBounds[active.metric]?.takeIf { it.isAttached }?.boundsInRoot()?.contains(active.center) == true
            if (overGhost) return active
        }
        val resolved = resolveCardDropTarget(active.preview, active.metric, active.center,
            rowBounds.mapNotNull { (index, coordinates) ->
                coordinates.takeIf { it.isAttached }?.boundsInRoot()?.let { index to it }
            }.toMap(),
            newRowEntry(active.original),
            trashBounds?.takeIf { it.isAttached }?.boundsInRoot(), active.createdRow,
            pointer = active.pointer, trashPadding = trashPadding)
        val target = resolved.row ?: return active.copy(hoveredRow = null, createdRow = null)
        if (columns) {
            val base = active.original + listOf(emptyList<PanelMetric>())
            if (target >= active.original.size) return active.copy(
                preview = reorderCardPreview(base, active.metric, base.lastIndex, 0),
                hoveredRow = base.lastIndex, createdRow = resolved.created)
            val sourceRow = base.indexOfFirst { active.metric in it }
            return active.copy(preview = if (sourceRow == target) base
                else swapCardPreview(base, active.metric, target, base[target].size),
                hoveredRow = target, createdRow = resolved.created)
        }
        val preview = if (target == active.preview.size) active.preview + listOf(emptyList())
            else active.preview
        if (target !in preview.indices) return active
        val currentRow = preview.indexOfFirst { active.metric in it }
        val currentIndex = preview[currentRow].indexOf(active.metric)
        val cards = preview[target]
        fun centerOf(metric: PanelMetric): Float? {
            if (columns) return cardBounds[metric]?.takeIf { it.isAttached }?.boundsInRoot()?.center?.x
            val item = rowScrolls[target]?.layoutInfo?.visibleItemsInfo?.firstOrNull {
                it.key == metric.storageKey && it.index == cards.indexOf(metric)
            } ?: return null
            return (rowBounds[target]?.takeIf { it.isAttached }?.boundsInRoot()?.left ?: return null) +
                item.offset + item.size / 2f
        }
        val index: Int
        if (target != currentRow) {
            index = cards.indexOfFirst { metric ->
                centerOf(metric)?.let { active.center.x < it } == true
            }.takeIf { it >= 0 } ?: cards.size
        } else index = adjacentCardIndex(currentIndex, cards.lastIndex, active.center.x,
            active.size.width, direction, cards.getOrNull(currentIndex - 1)?.let(::centerOf),
            cards.getOrNull(currentIndex + 1)?.let(::centerOf))
        if (target == currentRow && index == currentIndex)
            return active.copy(hoveredRow = target, createdRow = resolved.created)
        return active.copy(preview = reorderCardPreview(preview, active.metric, target, index),
            hoveredRow = target, createdRow = resolved.created)
    }
    /** The card under a lifted Space takes it; a row's empty end belongs to its last card. */
    fun relocateSpace(active: SpaceDrag): SpaceDrag {
        val center = active.center
        if (overTrash(active.pointer))
            return active.copy(to = null, overTrash = active.from != null)
        val hit = cardBounds.entries.firstOrNull { (_, bounds) ->
            bounds.isAttached && bounds.boundsInRoot().contains(center)
        }?.key
        val owner = hit ?: rowBounds.entries.firstOrNull { (index, bounds) ->
            latestRows.getOrNull(index)?.isNotEmpty() == true && bounds.isAttached && bounds.boundsInRoot().contains(center)
        }?.let { latestRows[it.key].last() }
        return active.copy(to = owner, overTrash = false)
    }
    val relocateLatest by rememberUpdatedState(::relocate)
    val relocateSpaceLatest by rememberUpdatedState(::relocateSpace)
    val preview = (drag ?: landing?.active)?.preview ?: rows
    val space = spaceDrag
    /** Cells as drawn: a lifted Space has left its card and widens the card it hovers. */
    fun shownCells(metric: PanelMetric): Int = cells(metric) -
        (if (space?.from == metric) 1 else 0) + (if (space?.to == metric) 1 else 0)
    val gapPixels = with(density) { SettingsGeometry.cardGap.roundToPx().toFloat() }
    // While a card or Space is held, one spare column lets it reach past the widest row.
    val spareColumn = if (drag != null || landing != null || space != null) 1 else 0
    // Layout rounds each width and the gap to whole pixels; the boundary math must too,
    // or the resize rule drifts toward one card.
    val columnPixels = if (columnWidth != null) List(
        (preview.maxOfOrNull { row -> row.sumOf(::shownCells) } ?: 0) + spareColumn,
    ) { with(density) { columnWidth(it).roundToPx().toFloat() } } else emptyList()
    val latestColumnPixels by rememberUpdatedState(columnPixels)
    fun spanPixels(start: Int, count: Int): Float =
        (start until start + count).sumOf { columnPixels.getOrElse(it) { 0f }.toDouble() }.toFloat() +
            gapPixels * (count - 1).coerceAtLeast(0)
    /** Start column of a card in the committed rows, for telling its Space cells from its own. */
    fun startColumn(metric: PanelMetric): Int {
        val row = latestRows.firstOrNull { metric in it } ?: return 0
        return row.takeWhile { it != metric }.sumOf { latestCells(it) }
    }
    LaunchedEffect(space != null) {
        while (spaceDrag != null) {
            withFrameNanos { }
            val active = spaceDrag ?: break
            val bounds = coordinates?.takeIf { it.isAttached }?.boundsInRoot() ?: break
            val step = when {
                active.center.x < bounds.left + edge -> -edge / 5
                active.center.x > bounds.right - edge -> edge / 5
                else -> 0f
            }
            if (step != 0f && columns) {
                columnScroll.scrollBy(step)
                spaceDrag = spaceDrag?.let(relocateSpaceLatest)
            }
        }
    }
    val displayed = if (preview.lastOrNull()?.isEmpty() == true) preview else preview + listOf(emptyList())
    val initialRowCount = remember { displayed.lastIndex }
    var rowSlots by remember { mutableIntStateOf(displayed.lastIndex) }
    SideEffect { if (rowSlots < displayed.lastIndex) rowSlots = displayed.lastIndex }
    val configuration = LocalViewConfiguration.current
    val quickDrag = remember(configuration) {
        object : ViewConfiguration by configuration {
            override val longPressTimeoutMillis = configuration.longPressTimeoutMillis / 2
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides quickDrag) {
    Box(Modifier.fillMaxWidth()
        .onGloballyPositioned { coordinates = it }
        .drawWithContent {
            drawContent()
            val index = resizingColumn
            val row = resizingRow
            val origin = coordinates?.takeIf { it.isAttached }?.localToRoot(Offset.Zero)
            val activeBounds = rowBounds[row]?.takeIf { it.isAttached }?.boundsInRoot()
            val slot = rowScrolls[row]?.layoutInfo?.visibleItemsInfo?.firstOrNull { it.index == index }
            val contentBounds = preview.indices.mapNotNull { rowIndex ->
                if (preview[rowIndex].isEmpty()) null
                else rowBounds[rowIndex]?.takeIf { it.isAttached }?.boundsInRoot()
            }
            if (origin != null && activeBounds != null && index != null &&
                (slot != null || columns) && contentBounds.isNotEmpty()) {
                val boundary = if (columns) columnBoundary(columnPixels, index,
                    SettingsGeometry.cardGap.roundToPx().toFloat(), columnScroll.value)
                    else slot!!.offset + slot.size + SettingsGeometry.cardGap.toPx() / 2
                val x = activeBounds.left + boundary - origin.x
                if (x in 0f..size.width) drawLine(resizeRule,
                    Offset(x, contentBounds.minOf { it.top } - origin.y),
                    Offset(x, contentBounds.maxOf { it.bottom } - origin.y), 2.dp.toPx())
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (landing != null || resizingColumn != null || handlePressed[0]) return@awaitEachGesture
                val point = coordinates?.takeIf { it.isAttached }?.localToRoot(down.position)
                    ?: return@awaitEachGesture
                val fromPalette = latestMoveSpace != null &&
                    spaceSourceBounds?.takeIf { it.isAttached }?.boundsInRoot()?.contains(point) == true
                val hit = if (fromPalette) null else cardBounds.entries.firstOrNull {
                    it.value.isAttached && it.value.boundsInRoot().contains(point)
                }
                if (hit == null && !fromPalette) return@awaitEachGesture
                if (hit != null && latestRows.none { hit.key in it }) return@awaitEachGesture
                // The palette Space lifts at once; cards wait for a long press so swipes still scroll.
                val press = if (fromPalette) down else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val pointer = coordinates?.takeIf { it.isAttached }?.localToRoot(press.position)
                    ?: return@awaitEachGesture
                // Unclipped geometry: a card scrolled partly out of view keeps its real origin and size.
                val origin = hit?.value?.positionInRoot()
                val size = hit?.value?.size?.let { Size(it.width.toFloat(), it.height.toFloat()) }
                // A press on a merged card's Space part lifts that Space, not the card.
                val spaceOwner = hit?.key?.takeIf { metric ->
                    latestColumns && latestMoveSpace != null && latestCells(metric) > 1 && origin != null &&
                        pointer.x - origin.x > latestColumnPixels.getOrElse(startColumn(metric)) { 0f } + gapPixels / 2
                }
                // LongPress is honored on every API level; GestureThresholdActivate is silent before Android 14.
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (fromPalette || spaceOwner != null) {
                    val cellWidth = if (spaceOwner != null)
                        latestColumnPixels.getOrElse(startColumn(spaceOwner) + latestCells(spaceOwner) - 1) { 0f }
                        else latestColumnPixels.lastOrNull() ?: with(density) { 48.dp.toPx() }
                    val cell = Size(cellWidth, size?.height ?: with(density) { SettingsGeometry.labelHeight.toPx() })
                    spaceDrag = relocateSpaceLatest(SpaceDrag(pointer, Offset(cell.width / 2, cell.height / 2), cell,
                        spaceOwner, spaceOwner, false, latestRows))
                    var completed = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == press.id } ?: break
                            if (!change.pressed) { completed = true; change.consume(); break }
                            if (event.changes.count { it.pressed } != 1) break
                            change.consume()
                            val moved = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position) ?: continue
                            spaceDrag = spaceDrag?.let { relocateSpaceLatest(it.copy(pointer = moved)) }
                        }
                    } finally {
                        val active = spaceDrag
                        spaceDrag = null
                        val move = latestMoveSpace
                        if (completed && active != null && move != null && active.original == latestRows) {
                            if (active.overTrash) move(active.from, null)
                            else if (active.to != null && active.to != active.from) move(active.from, active.to)
                        }
                    }
                    return@awaitEachGesture
                }
                hit ?: return@awaitEachGesture
                drag = CardDrag(hit.key, pointer, pointer - origin!!, size!!,
                     latestRows, latestRows + listOf(emptyList<PanelMetric>()),
                    latestRows.indexOfFirst { hit.key in it })
                var completed = false
                try {
                    while (true) {
                        // Claim an established drag BEFORE the nested LazyRow or pager can scroll.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == press.id } ?: break
                        if (!change.pressed) {
                            completed = true
                            change.consume()
                            break
                        }
                        if (event.changes.count { it.pressed } != 1) break
                        val delta = change.positionChange()
                        change.consume()
                        drag = drag?.let {
                            val point = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position)
                                ?: return@let it
                            relocateLatest(it.copy(pointer = point), delta.x)
                        }
                    }
                } finally {
                    val active = drag
                    drag = null
                    val overTrash = active != null && overTrash(active.pointer)
                    if (completed && active != null && active.original == latestRows && overTrash) {
                        if (latestCanRemove) landing = CardLanding(active, active.pointer - active.pickup, removing = true)
                    } else if (completed && active?.hoveredRow != null && active.original == latestRows) {
                        val targetRow = active.preview.indexOfFirst { active.metric in it }
                        val row = rowBounds[targetRow]?.takeIf { it.isAttached }?.boundsInRoot()
                        val slot = rowScrolls[targetRow]?.layoutInfo?.visibleItemsInfo?.firstOrNull {
                            it.key == active.metric.storageKey
                        }
                        val target = if (!latestColumns && row != null && slot != null) {
                            Offset(row.left + slot.offset, row.top + (row.height - active.size.height) / 2)
                        // Unclipped: a slot scrolled out of view is still the card's real destination.
                        } else cardBounds[active.metric]?.takeIf { it.isAttached }?.positionInRoot()
                            ?: (active.pointer - active.pickup)
                        landing = CardLanding(active, target)
                    }
                }
            }
        }) {
        Column {
            header(CardRowsHeader(drag != null || space != null, trash = {
                ConstructorDropZone(true, drag?.let { overTrash(it.pointer) } == true || space?.overTrash == true, enabled && canRemove,
                    Modifier.size(48.dp).onGloballyPositioned { trashBounds = it })
            }, spaceSource = Modifier.onGloballyPositioned { spaceSourceBounds = it }))
            repeat(maxOf(rowSlots, displayed.lastIndex)) { rowIndex ->
                val currentCards = preview.getOrNull(rowIndex)?.takeIf { it.isNotEmpty() }
                // A disappearing source keeps only its geometry, not duplicate cards.
                val cards = currentCards ?: emptyList()
                var populatedHeight by remember { mutableIntStateOf(0) }
                val visibility = remember { MutableTransitionState(rowIndex < initialRowCount) }
                visibility.targetState = currentCards != null
                AnimatedVisibility(visibleState = visibility,
                    enter = expandVertically(tween(180), expandFrom = Alignment.Top) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(180))) {
                val scroll = rememberLazyListState()
                val hovered = drag?.hoveredRow == rowIndex
                LaunchedEffect(drag?.metric, hovered) {
                    if (!hovered) return@LaunchedEffect
                    while (drag != null) {
                        withFrameNanos { }
                        val active = drag ?: break
                        val bounds = rowBounds[rowIndex]?.takeIf { it.isAttached }?.boundsInRoot() ?: break
                        val step = when {
                            active.center.x < bounds.left + edge -> -edge / 5
                            active.center.x > bounds.right - edge -> edge / 5
                            else -> 0f
                        }
                        if (step != 0f) {
                            if (latestColumns) columnScroll.scrollBy(step) else scroll.scrollBy(step)
                            drag = drag?.let { relocateLatest(it, step) }
                        }
                    }
                }
                DisposableEffect(rowIndex) {
                    rowScrolls[rowIndex] = scroll
                    onDispose { rowBounds.remove(rowIndex); rowScrolls.remove(rowIndex) }
                }
                Box(Modifier.fillMaxWidth().animateContentSize(tween(180), alignment = Alignment.TopStart)
                    .padding(top = if (rowIndex == 0) 0.dp else rowGap)
                    .onSizeChanged { if (cards.isNotEmpty()) populatedHeight = it.height }
                    .then(if (cards.isEmpty()) Modifier else Modifier.onGloballyPositioned { rowBounds[rowIndex] = it })
                    .semantics { contentDescription = "$title row ${rowIndex + 1}" },
                ) {
                    if (cards.isEmpty()) {
                        Spacer(Modifier.height(with(density) { populatedHeight.toDp() }))
                    } else {
                        // Overflow shading and native overscroll are separate affordances.
                        if (columns) {
                            val contentWidth = with(density) { columnContentWidth(columnPixels, gapPixels).toDp() }
                            // Handles live inside the scrolled content, so a swipe that starts on a
                            // boundary still scrolls the row until a long press arms the resize.
                            Box(Modifier.fillMaxWidth().nestedScroll(HorizontalRowScrollBoundary)
                                .horizontalScrollEdgeShading(columnScroll, ds.cooltool.cockpit.theme.Cockpit.colors.bg)
                                .horizontalScroll(columnScroll)
                                .widthIn(min = contentWidth)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(SettingsGeometry.cardGap),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    var start = 0
                                    cards.forEach { metric ->
                                        val count = shownCells(metric)
                                        val width = with(density) { spanPixels(start, count).toDp() }
                                        start += count
                                        key(metric.storageKey) {
                                            DisposableEffect(metric) { onDispose { cardBounds.remove(metric) } }
                                            AnimatedConstructorCard(Modifier.onGloballyPositioned { cardBounds[metric] = it },
                                                animate = resizingColumn == null, memory = cardPositions, id = metric) {
                                                val active = (drag ?: landing?.active)?.takeIf { it.metric == metric }
                                                if (active == null) tile(metric, width)
                                                else with(density) { CardGhost(width, active.size.height.toDp()) }
                                            }
                                        }
                                    }
                                }
                                if (enabled && drag == null && landing == null && space == null) {
                                    // One handle at each card's right edge; none inside a merged card.
                                    var end = -1
                                    cards.forEach { metric ->
                                        end += shownCells(metric)
                                        val index = end
                                        val boundary = columnBoundary(columnPixels, index, gapPixels, 0)
                                        key(index) {
                                            ColumnResizeHandle(index, columnWidth(index),
                                                resizing = {
                                                    resizingColumn = if (it) index else null
                                                    resizingRow = if (it) rowIndex else null
                                                }, resizeColumn = resizeColumn,
                                                widthRange = columnWidthRange, resizeStepDp = columnResizeStepDp,
                                                pressed = { handlePressed[0] = it },
                                                modifier = Modifier.offset {
                                                    IntOffset((boundary - with(density) {
                                                        (SettingsGeometry.columnResizeTouchWidth / 2).toPx()
                                                    }).roundToInt(), 0)
                                                })
                                        }
                                    }
                                }
                            }
                        } else LazyRow(Modifier.fillMaxWidth().nestedScroll(HorizontalRowScrollBoundary)
                            .horizontalScrollEdgeShading(
                            scroll, ds.cooltool.cockpit.theme.Cockpit.colors.bg), state = scroll,
                            horizontalArrangement = Arrangement.spacedBy(SettingsGeometry.cardGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            itemsIndexed(cards, key = { _, metric -> metric.storageKey }) { _, metric ->
                                DisposableEffect(metric) { onDispose { cardBounds.remove(metric) } }
                                 Box(Modifier.then(if (drag != null || landing != null) Modifier.animateItem() else Modifier)
                                    .onGloballyPositioned { cardBounds[metric] = it }) {
                                    val active = (drag ?: landing?.active)?.takeIf { it.metric == metric }
                                    if (active == null) tile(metric, null)
                                    else with(density) { CardGhost(active.size.width.toDp(), active.size.height.toDp()) }
                                 }
                            }
                        }
                    }
                }
                }
            }
            // Stable siblings of the animated rows: never enter/exit or change identity.
        }
        // Mockup `.is-lifted`: the card rises (scale 1.06) and tilts while held, then
        // settles flat during the landing animation.
        val lift by animateFloatAsState(if (drag != null || space != null) 1f else 0f,
            if (drag != null || space != null) Cockpit.motion.medium(CockpitMotion.EaseSpring) else Cockpit.motion.tween(180),
            label = "card lift")
        val overTrash = drag?.let { overTrash(it.pointer) } == true || landing?.removing == true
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
                rotationZ = liftTilt * lift
                alpha = scale
            }.zIndex(1f)) {
                CompositionLocalProvider(LocalCardLift provides
                    if (overTrash) CardLift.Removing else CardLift.Lifted) {
                    tile(active.metric, if (columns) with(density) { active.size.width.toDp() } else null)
                }
            }
        }
        space?.let { active ->
            Box(Modifier.offset {
                val position = active.pointer - active.pickup -
                    (coordinates?.takeIf { it.isAttached }?.localToRoot(Offset.Zero) ?: Offset.Zero)
                IntOffset(position.x.roundToInt(), position.y.roundToInt())
            }.graphicsLayer {
                scaleX = 1f + .06f * lift
                scaleY = 1f + .06f * lift
                rotationZ = liftTilt * lift
            }.zIndex(1f)) {
                with(density) {
                    Box(Modifier.size(active.size.width.toDp(), active.size.height.toDp())
                        .constructorCard(if (active.overTrash) CardLift.Removing else CardLift.Lifted))
                }
            }
        }
    }
    }
}
