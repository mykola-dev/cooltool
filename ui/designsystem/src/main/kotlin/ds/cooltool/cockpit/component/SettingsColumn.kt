package ds.cooltool.cockpit.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.theme.rowWiseVerticalFocus

val LocalRowContentPadding = staticCompositionLocalOf { 0.dp }

private object FullWidthContent : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = FullWidthContent
}

/** Keeps a page row's hit area full width; its content owns the horizontal inset. */
fun Modifier.ctFullWidthContent(): Modifier = then(FullWidthContent)

private object SectionBreak : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = SectionBreak
}

/**
 * Marks a divider between sections: [CtSettingsColumn] shows it only between two visible rows, so an
 * optional section that turns out empty leaves no double, leading or trailing divider.
 */
fun Modifier.ctSectionBreak(): Modifier = then(SectionBreak)

/** Page spacing without putting horizontal padding outside clickable list rows. */
@Composable
fun CtSettingsColumn(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 16.dp,
    spacing: Dp = 8.dp,
    /** Overlay drawn over the bottom of this scrolling page (navigation bar): focus scrolls clear of it. */
    obscuredBottom: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val rows = if (ds.cooltool.cockpit.theme.isTelevision) Modifier.rowWiseVerticalFocus() else Modifier
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val outerSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val obscuredPx = with(androidx.compose.ui.platform.LocalDensity.current) { obscuredBottom.toPx() }
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val pageSpec = if (obscuredPx > 0f) androidx.compose.runtime.remember(obscuredPx) {
        ds.cooltool.cockpit.theme.ObscuredBottomBringIntoViewSpec(obscuredPx)
    } else outerSpec
    // The page's own scroll (in [modifier]) uses [pageSpec]; nested scrollers keep the outer one.
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    CompositionLocalProvider(LocalRowContentPadding provides horizontalPadding,
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pageSpec) {
        Layout(content = {
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides outerSpec, content = content)
        }, modifier = modifier.then(rows)) { measurables, constraints ->
            val inset = horizontalPadding.roundToPx()
            val top = verticalPadding.roundToPx()
            val gap = spacing.roundToPx()
            val width = constraints.maxWidth
            val measured = measurables.map { measurable ->
                val x = if (measurable.parentData === FullWidthContent) 0 else inset
                val child = measurable.measure(constraints.copy(
                    minWidth = 0, maxWidth = (width - x * 2).coerceAtLeast(0),
                    minHeight = 0,
                ))
                Triple(child, x, measurable.parentData === SectionBreak)
            }
            // A break waits for the next visible row, and only counts after one.
            val children = buildList {
                var pending: Pair<androidx.compose.ui.layout.Placeable, Int>? = null
                var content = false
                measured.forEach { (child, x, section) ->
                    if (section) { if (content && pending == null) pending = child to x }
                    else {
                        if (child.height > 0) {
                            pending?.let(::add)
                            pending = null
                            content = true
                        }
                        add(child to x)
                    }
                }
            }
            val height = top * 2 + children.sumOf { it.first.height } + gap * (children.size - 1).coerceAtLeast(0)
            layout(width, constraints.constrainHeight(height)) {
                var y = top
                children.forEach { (child, x) ->
                    child.placeRelative(x, y)
                    y += child.height + gap
                }
            }
        }
    }
}
