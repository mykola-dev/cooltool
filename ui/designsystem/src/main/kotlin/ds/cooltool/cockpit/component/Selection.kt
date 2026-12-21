package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import ds.cooltool.cockpit.theme.focusEntersAt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import ds.cooltool.cockpit.effect.well
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.cockpit.theme.CockpitShapes

data class CtSegment<T>(
    val value: T,
    val label: String,
    val icon: CockpitIcon? = null,
    /** Merged into the label text, e.g. a bold or italic glyph that shows the option itself. */
    val labelStyle: androidx.compose.ui.text.TextStyle? = null,
    /** Spoken name when [label] is only a glyph. */
    val spokenLabel: String? = null,
)

/** Corner radii of the sliding ink: pill on the outer ends, small square joins inside. */
data class SegmentInkCorners(val start: Float, val end: Float)

fun segmentInkCorners(index: Int, count: Int, pill: Float, small: Float) = SegmentInkCorners(
    start = if (index == 0) pill else small,
    end = if (index == count - 1) pill else small,
)

/**
 * Single-selection radio group whose accent "ink" travels between options, morphing
 * its position, width and corner radii together (320 ms). [selected] may be null (or a
 * value not among [options]): the ink then drains like liquid — it contracts into a
 * droplet and vanishes — and a later selection pours in from a droplet at that option,
 * spreading with a springy wobble.
 */
@Composable
fun <T> CtSegmented(
    options: List<CtSegment<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    fill: Boolean = false,
    iconOnly: Boolean = false,
    enabled: Boolean = true,
    /** Optional description right under the group; takes no space when null. */
    help: String? = null,
) {
    if (help == null) {
        SegmentedGroup(options, selected, onSelect, contentDescription, modifier, small, fill, iconOnly, enabled)
    } else androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SegmentedGroup(options, selected, onSelect, contentDescription, Modifier, small, fill, iconOnly, enabled)
        CtDescription(help)
    }
}

@Composable
private fun <T> SegmentedGroup(
    options: List<CtSegment<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    contentDescription: String,
    modifier: Modifier,
    small: Boolean,
    fill: Boolean,
    iconOnly: Boolean,
    enabled: Boolean,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val density = LocalDensity.current
    val compactIcons = iconOnly && small
    val bounds = remember(options.size) { mutableStateListOf(*Array(options.size) { Rect.Zero }) }
    val index = options.indexOfFirst { it.value == selected }
    val hasSelection = index >= 0
    // The ink keeps its last place while draining away after the selection is cleared.
    var inkIndex by remember { mutableIntStateOf(index) }
    if (hasSelection && inkIndex != index) inkIndex = index
    val itemBounds = bounds.getOrNull(inkIndex) ?: Rect.Zero
    val target = if (compactIcons && itemBounds != Rect.Zero) {
        // A 32 dp visual track with 3 dp inset ink and independent 48 dp hit areas.
        val inset = (itemBounds.height - with(density) { 26.dp.toPx() }) / 2
        val edgeInset = with(density) { 3.dp.toPx() }
        Rect(itemBounds.left + if (inkIndex == 0) edgeInset else 0f, itemBounds.top + inset,
            itemBounds.right - if (inkIndex == options.lastIndex) edgeInset else 0f, itemBounds.bottom - inset)
    } else itemBounds
    val smallPx = with(density) { CockpitShapes.radiusSmall.toPx() }
    val corners = segmentInkCorners(inkIndex.coerceAtLeast(0), options.size, target.height / 2, smallPx)
    val x = remember { Animatable(0f) }
    val w = remember { Animatable(0f) }
    val rs = remember { Animatable(0f) }
    val re = remember { Animatable(0f) }
    val level = remember { Animatable(if (hasSelection) 1f else 0f) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(target, hasSelection) {
        if (target == Rect.Zero) return@LaunchedEffect
        suspend fun snapShape() {
            x.snapTo(target.left); w.snapTo(target.width); rs.snapTo(corners.start); re.snapTo(corners.end)
        }
        if (!ready || motion.reduced) {
            snapShape(); level.snapTo(if (hasSelection) 1f else 0f); ready = true
            return@LaunchedEffect
        }
        if (!hasSelection) {
            // Drain: spread collapses into a droplet, the droplet shrinks away.
            level.animateTo(0f, tween(300, easing = CockpitMotion.EaseStandard))
            return@LaunchedEffect
        }
        coroutineScope {
            if (level.value < .05f) snapShape() else {
                val spec = motion.tween<Float>(320, CockpitMotion.EaseStandard)
                launch { x.animateTo(target.left, spec) }
                launch { w.animateTo(target.width, spec) }
                launch { rs.animateTo(corners.start, spec) }
                launch { re.animateTo(corners.end, spec) }
            }
            // Pour: an underdamped spring lets the spread overshoot and wobble back.
            launch { level.animateTo(1f, spring(dampingRatio = .48f, stiffness = 260f)) }
        }
    }

    val track = CockpitShapes.pill
    // Compact icon segments draw a 26 dp pill inside a 48 dp hit area: the ring follows the pill.
    val focusRing = ds.cooltool.cockpit.theme.rememberCtIndication(
        if (compactIcons) remember { CenteredPillShape(48.dp - 26.dp) } else track)
    val haptics = LocalHapticFeedback.current
    var tooltip by remember { mutableStateOf<Int?>(null) }
    Box(
        modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .alpha(if (enabled) 1f else .38f)
            .then(if (compactIcons) Modifier.heightIn(min = 48.dp).padding(horizontal = 3.dp)
                else Modifier.well(track, ring = c.line).padding(3.dp)),
    ) {
        if (compactIcons) Box(Modifier.matchParentSize().padding(vertical = 8.dp).well(track, ring = c.line))
        // Clip the ink layer only, including spring overshoot and shadows. The
        // selectable rows keep their full 48 dp geometry outside the visual track.
        Box(Modifier.matchParentSize().then(if (compactIcons) Modifier.drawWithContent {
            val inset = 3.dp.toPx()
            val top = 11.dp.toPx()
            val height = (size.height - 2 * top).coerceAtLeast(0f)
            val path = Path().apply {
                addRoundRect(RoundRect(inset, top, (size.width - inset).coerceAtLeast(inset), top + height,
                    CornerRadius(height / 2)))
            }
            clipPath(path) { this@drawWithContent.drawContent() }
        } else Modifier)) {
        if (ready && target != Rect.Zero && level.value > 0f) {
            val ink = liquidInk(level.value, x.value, w.value, target.top, target.height, rs.value, re.value,
                with(density) { 6.dp.toPx() })
            val inkShape = RoundedCornerShape(topStart = ink.startRadius, bottomStart = ink.startRadius,
                topEnd = ink.endRadius, bottomEnd = ink.endRadius)
            with(density) {
                Box(
                    Modifier.offset(x = ink.left.toDp(), y = ink.top.toDp()).size(ink.width.toDp(), ink.height.toDp())
                        .dropShadow(inkShape, Shadow(6.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .45f * ink.body))
                        .background(Brush.verticalGradient(listOf(c.accentStrong, c.accent)), inkShape)
                        .innerShadow(inkShape, Shadow(0.dp, Color.White, offset = DpOffset(0.dp, 1.dp), alpha = .35f * ink.body)),
                )
            }
        }
        }
        Row(
            Modifier.selectableGroup().then(if (fill) Modifier.fillMaxWidth() else Modifier),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEachIndexed { i, option ->
                val on = i == index
                val showName = stringResource(R.string.show_name)
                // Text turns dark only once the liquid has spread under it.
                val inked = on || (i == inkIndex && level.value > .7f)
                val color by animateColorAsState(
                    if (inked) c.onAccent else c.fg2,
                    motion.tween(200, CockpitMotion.EaseOut, delayMillis = 60), label = "segment text",
                )
                val first = i == 0
                val last = i == options.lastIndex
                Row(
                    Modifier.then(if (fill) Modifier.weight(1f) else Modifier)
                        .heightIn(min = if (iconOnly) 48.dp else if (small) 32.dp else 40.dp).widthIn(min = 48.dp)
                        .onPlaced { bounds[i] = Rect(it.positionInParent(), it.size.toSize()) }
                        .then(if (compactIcons) Modifier.drawWithContent {
                            // Clip drawing only: clipping the hit-test layer would shrink the
                            // 48 dp target to the compact visual button's 26 dp inner height.
                            val height = 26.dp.toPx().coerceAtMost(size.height)
                            val top = (size.height - height) / 2
                            val radii = segmentInkCorners(i, options.size, height / 2, smallPx)
                            val start = CornerRadius(radii.start)
                            val end = CornerRadius(radii.end)
                            val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) start else end
                            val right = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) end else start
                            val path = Path().apply {
                                val inset = 3.dp.toPx()
                                addRoundRect(RoundRect(if (first) inset else 0f, top,
                                    size.width - if (last) inset else 0f, top + height,
                                    left, right, right, left))
                            }
                            clipPath(path) { this@drawWithContent.drawContent() }
                        } else Modifier.clip(track))
                        .then(if (iconOnly) Modifier.combinedClickable(
                            interactionSource = null, indication = focusRing,
                            enabled = enabled, role = Role.RadioButton,
                            onLongClickLabel = showName,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                tooltip = i
                            },
                            onClick = { onSelect(option.value) },
                        ).semantics { this.selected = on }
                        else Modifier.selectable(on, interactionSource = null, indication = focusRing, enabled = enabled,
                            role = Role.RadioButton) { onSelect(option.value) })
                        .semantics { this.contentDescription = "$contentDescription: ${option.spokenLabel ?: option.label}" }
                        // Side padding 40% under the mockup's (2026-12-08) so three labelled segments fit narrow phones.
                        .padding(
                            start = if (first) (if (small) 7.dp else 12.dp) else if (small) 5.dp else 10.dp,
                            end = if (last) (if (small) 7.dp else 12.dp) else if (small) 5.dp else 10.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(if (small) 6.dp else 8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.icon != null) Box(contentAlignment = Alignment.Center) {
                        CtIcon(option.icon, null, size = if (small) 16.dp else 18.dp, tint = color)
                        // Icon-only options name themselves on long press. The popup sits in the icon's
                        // box: as a Row child it would add a spacing slot and shift the icon sideways.
                        if (iconOnly) CtTooltip(option.label, tooltip == i, { if (tooltip == i) tooltip = null })
                    }
                    if (!iconOnly) {
                        val base = Cockpit.type.label.let { if (small) it.copy(style = it.style.copy(fontSize = 13.sp)) else it }
                        val style = option.labelStyle?.let { base.copy(style = base.style.merge(it)) } ?: base
                        CtText(option.label, style, color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A pill [trim] shorter than its box, centred vertically (the compact segment's visual button). */
private class CenteredPillShape(private val trim: androidx.compose.ui.unit.Dp) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val half = with(density) { trim.toPx() } / 2
        val height = (size.height - 2 * half).coerceAtLeast(0f)
        return androidx.compose.ui.graphics.Outline.Rounded(
            RoundRect(0f, half, size.width, half + height, CornerRadius(height / 2)))
    }
}

/** Geometry of the liquid ink at fill [level] (0 = gone, 1 = settled; may overshoot). */
internal data class LiquidInk(
    val left: Float, val top: Float, val width: Float, val height: Float,
    val startRadius: Float, val endRadius: Float, val body: Float,
)

/**
 * 0–.4: a round droplet grows to the track height at the segment centre; .4–1: it spreads
 * sideways to the segment width, squashing slightly mid-spread, while the pill ends morph
 * to the segment's corners. Overshoot past 1 bulges at most [maxBulge] past the segment.
 */
internal fun liquidInk(
    level: Float, x: Float, w: Float, top: Float, h: Float, startRadius: Float, endRadius: Float, maxBulge: Float,
): LiquidInk {
    val drop = (level / .4f).coerceIn(0f, 1f)
    val spread = (level - .4f) / .6f
    val cx = x + w / 2
    val cy = top + h / 2
    val d = h * drop
    // Never coerceIn(d, w + bulge): a segment narrower than the track height (or a zero
    // width before the first layout) would make that range empty and throw.
    val width = if (spread <= 0f) d else minOf(d + (w - d) * spread, maxOf(w, d) + maxBulge).coerceAtLeast(0f)
    val squash = if (spread in 0f..1f) 1f - .12f * kotlin.math.sin(Math.PI.toFloat() * spread) else 1f
    val height = d * squash
    val morph = spread.coerceIn(0f, 1f)
    val pill = height / 2
    return LiquidInk(
        left = cx - width / 2, top = cy - height / 2, width = width, height = height,
        startRadius = pill + (startRadius - pill) * morph, endRadius = pill + (endRadius - pill) * morph,
        body = drop,
    )
}

private val Int.sp get() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

/**
 * 36 dp top tabs with equal columns. [inkPosition] (fractional page index) lets a
 * pager drive the indicator continuously; otherwise it animates to [selectedIndex].
 */
@Composable
fun CtTabs(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inkPosition: (() -> Float)? = null,
) {
    val c = Cockpit.colors
    val animated = remember { Animatable(selectedIndex.toFloat()) }
    val motion = Cockpit.motion
    LaunchedEffect(selectedIndex) { animated.animateTo(selectedIndex.toFloat(), motion.medium()) }
    val tabFocus = remember(titles.size) { List(titles.size) { FocusRequester() } }
    Row(
        modifier.fillMaxWidth().height(Cockpit.sizes.tab).selectableGroup()
            .focusEntersAt(tabFocus.getOrNull(selectedIndex))
            .drawBehind {
                drawRect(Color.White.copy(alpha = .04f), size = Size(size.width, 1.dp.toPx()))
                val n = titles.size.coerceAtLeast(1)
                val cell = size.width / n
                val position = (inkPosition?.invoke() ?: animated.value).coerceIn(0f, (n - 1).toFloat())
                // Full tab width (maintainer request; the mockup insets it 16 dp).
                val h = 2.dp.toPx()
                drawRect(c.accent, Offset(position * cell, size.height - h), Size(cell, h))
            },
    ) {
        titles.forEachIndexed { i, title ->
            val on = i == selectedIndex
            val color by animateColorAsState(if (on) c.accent else c.fg3, motion.short(), label = "tab")
            Box(
                Modifier.weight(1f).fillMaxWidth().height(Cockpit.sizes.tab)
                    .focusRequester(tabFocus[i])
                    .selectable(on, enabled = enabled, role = Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                CtText(title, Cockpit.type.tab, color = color, maxLines = 1)
            }
        }
    }
}

/**
 * Multi-selection twin of [CtSegmented]: the same track, but each option toggles on its own and
 * carries its own ink, which fades in place instead of travelling. Options in [disabled] keep
 * their state but cannot change; [help] sits under the group.
 */
@Composable
fun <T> CtMultiSegmented(
    options: List<CtSegment<T>>,
    selected: Set<T>,
    onToggle: (T, Boolean) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabled: Set<T> = emptySet(),
    help: String? = null,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val track = CockpitShapes.pill
    val focusRing = ds.cooltool.cockpit.theme.rememberCtIndication(track)
    val smallRadius = CockpitShapes.radiusSmall
    val pillEnd = androidx.compose.foundation.shape.CornerSize(50)
    val smallEnd = androidx.compose.foundation.shape.CornerSize(smallRadius)
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().alpha(if (enabled) 1f else .38f).well(track, ring = c.line).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEachIndexed { i, option ->
                val on = option.value in selected
                val active = enabled && option.value !in disabled
                val ink by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f,
                    motion.tween(200, CockpitMotion.EaseStandard), label = "segment ink")
                val color by animateColorAsState(if (on) c.onAccent else c.fg2,
                    motion.tween(200, CockpitMotion.EaseOut), label = "segment text")
                val inkShape = when {
                    options.size == 1 -> track
                    // RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart): pill outer ends, small joins.
                    i == 0 -> RoundedCornerShape(pillEnd, smallEnd, smallEnd, pillEnd)
                    i == options.lastIndex -> RoundedCornerShape(smallEnd, pillEnd, pillEnd, smallEnd)
                    else -> RoundedCornerShape(smallRadius)
                }
                Row(
                    Modifier.weight(1f).heightIn(min = 40.dp).widthIn(min = 48.dp)
                        .alpha(if (active || !enabled) 1f else .38f)
                        .clip(inkShape)
                        .drawBehind {
                            if (ink > 0f) {
                                val outline = inkShape.createOutline(size, layoutDirection, this)
                                drawOutline(outline, Brush.verticalGradient(listOf(c.accentStrong, c.accent)), alpha = ink)
                            }
                        }
                        .toggleable(on, interactionSource = null, indication = focusRing, enabled = active,
                            role = Role.Checkbox) { onToggle(option.value, it) }
                        .semantics { this.contentDescription = "$contentDescription: ${option.spokenLabel ?: option.label}" }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.icon != null) CtIcon(option.icon, null, size = 18.dp, tint = color)
                    CtText(option.label, option.labelStyle?.let { Cockpit.type.label.copy(style = Cockpit.type.label.style.merge(it)) }
                        ?: Cockpit.type.label, color = color, maxLines = 1)
                }
            }
        }
        if (help != null) CtDescription(help)
    }
}
