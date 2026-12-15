package ds.cooltool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import ds.cooltool.designsystem.HorizontalRowScrollBoundary
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HorizontalRowScrollBoundaryTest {
    @Test fun consumesHorizontalRemainderAtEitherEndButLeavesVerticalScrolling() {
        listOf(-120f, 120f).forEach { x ->
            assertEquals(Offset(x, 0f), HorizontalRowScrollBoundary.onPostScroll(
                Offset(40f, 0f), Offset(x, 75f), NestedScrollSource.UserInput))
        }
        assertEquals(Offset.Zero, HorizontalRowScrollBoundary.onPostScroll(
            Offset.Zero, Offset(0f, 75f), NestedScrollSource.UserInput))
    }

    @Test fun leavesChildScrollingAndPreFlingUntouched() = runBlocking {
        assertEquals(Offset.Zero, HorizontalRowScrollBoundary.onPreScroll(
            Offset(120f, 75f), NestedScrollSource.UserInput))
        assertEquals(Velocity.Zero, HorizontalRowScrollBoundary.onPreFling(Velocity(900f, 300f)))
        assertEquals(Offset.Zero, HorizontalRowScrollBoundary.onPostScroll(
            Offset(120f, 0f), Offset.Zero, NestedScrollSource.UserInput))
    }

    @Test fun containsHorizontalFlingAndAnimationRemaindersInBothDirections() = runBlocking {
        listOf(-900f, 900f).forEach { x ->
            assertEquals(Velocity(x, 0f), HorizontalRowScrollBoundary.onPostFling(
                Velocity(200f, 0f), Velocity(x, 300f)))
            assertEquals(Offset(x, 0f), HorizontalRowScrollBoundary.onPostScroll(
                Offset.Zero, Offset(x, 75f), NestedScrollSource.SideEffect))
        }
    }
}
