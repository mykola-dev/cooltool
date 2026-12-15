package ds.cooltool.cockpit.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec

/**
 * Brings focused content into the part of a scroll viewport that is not covered by
 * [obscuredBottomPx] of overlay at its bottom (the navigation bar and power cradle drawn
 * over the page), so the page can keep scrolling under that overlay.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class ObscuredBottomBringIntoViewSpec(private val obscuredBottomPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val visible = (containerSize - obscuredBottomPx).coerceAtLeast(0f)
        val end = offset + size
        return when {
            offset >= 0f && end <= visible -> 0f
            // Taller than the visible part and already covering it: leave it.
            offset < 0f && end > visible -> 0f
            offset < 0f -> offset
            // Align the end with the visible bottom, never past the item's own start.
            else -> minOf(end - visible, offset)
        }
    }
}
