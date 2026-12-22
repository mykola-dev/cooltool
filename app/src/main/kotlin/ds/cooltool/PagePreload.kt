package ds.cooltool

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import ds.cooltool.cockpit.theme.isTelevision
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** After the screen's 240 ms entry fade, with a little slack. */
private const val PreloadDelayMillis = 300L

/**
 * How many pages beyond the visible one [pager] composes. Composition runs on the main thread, so
 * the hidden pages are prepared only once the screen has entered and its data is [ready], one page
 * per step, never during a swipe. Afterwards every page stays composed, so neither a swipe nor a
 * tab jump composes one mid-animation. The pager still composes any page entering the viewport
 * before then. TV has no swiping; composing only the shown page keeps remote focus on it.
 */
@Composable
internal fun preloadedPages(pager: PagerState, ready: Boolean = true): Int {
    if (isTelevision) return 0
    var preloaded by remember(pager) { mutableIntStateOf(0) }
    if (ready) {
        LaunchedEffect(pager) {
            if (preloaded > 0) return@LaunchedEffect
            withFrameNanos { }
            delay(PreloadDelayMillis)
            for (pages in 1 until pager.pageCount) {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                preloaded = pages
                withFrameNanos { }
                withFrameNanos { }
            }
        }
    }
    return preloaded
}
