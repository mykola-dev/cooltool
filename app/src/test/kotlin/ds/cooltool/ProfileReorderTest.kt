package ds.cooltool

import ds.cooltool.metrics.PanelProfile
import ds.cooltool.metrics.ProfileCollection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileReorderTest {
    private val ids = listOf("a", "b", "c", "d")
    private val heights = mapOf("a" to 100, "b" to 60, "c" to 100, "d" to 100)
    private fun target(from: Int, dy: Float) = reorderTarget(ids, from, dy) { heights.getValue(it) }

    @Test fun aLazySectionCannotSkipUnmeasuredRowsOrCrossItsBoundary() {
        val rows = List(100) { it.toString() }
        fun landing(from: Int, distance: Float) =
            reorderTarget(rows, from, distance) { if (it == rows[from]) 100 else 0 }
        assertEquals(50, landing(50, 50f))
        assertEquals(51, landing(50, 51f))
        assertEquals(48, landing(50, -151f))
        assertEquals(99, landing(97, 1000f))
        assertEquals(0, landing(1, -1000f))
        assertEquals(0, reorderTarget(rows, 0, 500f) { 0 })
        assertEquals(-1, reorderTarget(rows, -1, 500f) { error("No active drag") })
    }

    @Test fun measuredNeighborsKeepTheirOwnMidpointAcrossTheViewportEdge() {
        fun landing(dy: Float) = reorderTarget(ids, 0, dy) { id ->
            when (id) {
                "a" -> 100
                "b" -> 60
                else -> 0
            }
        }
        assertEquals(1, landing(110f))
        assertEquals(2, landing(111f))
    }

    @Test fun aRowPassesANeighborOnceItCrossesHalfOfIt() {
        assertEquals(0, target(0, 29f))
        assertEquals(1, target(0, 31f))
        assertEquals(1, target(0, 60f + 49f))
        assertEquals(2, target(0, 60f + 51f))
        assertEquals(3, target(0, 10_000f))
        assertEquals(3, target(3, 49f))
        assertEquals(2, target(3, -51f))
        assertEquals(0, target(3, -10_000f))
    }

    @Test fun movingKeepsTheActiveProfileAndEveryProfile() {
        val collection = ProfileCollection("b", ids.map { PanelProfile(it, it.uppercase()) })
        val moved = collection.move("a", 2)
        assertEquals(listOf("b", "c", "a", "d"), moved.profiles.map { it.id })
        assertEquals("b", moved.activeId)
        assertEquals(listOf("a", "b", "c", "d"), moved.move("a", 0).profiles.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { collection.move("a", 4) }
    }

    @Test fun autoScrollRampsInsideTheEdgeZonesOnly() {
        fun speed(y: Float) = autoScrollSpeed(y, top = 100f, bottom = 1100f, zone = 50f, max = 1000f)
        assertEquals(0f, speed(600f), 0f)
        assertEquals(0f, speed(150f), 0f)
        assertEquals(-500f, speed(125f), .01f)
        assertEquals(-1000f, speed(40f), 0f)
        assertEquals(500f, speed(1075f), .01f)
        assertEquals(1000f, speed(1300f), 0f)
        // A short viewport shrinks the zones to a third of it each, leaving a still middle.
        assertEquals(0f, autoScrollSpeed(50f, 0f, 90f, 50f, 1000f), 0f)
        assertEquals(0f, autoScrollSpeed(10f, 10f, 10f, 50f, 1000f), 0f)
    }
}
