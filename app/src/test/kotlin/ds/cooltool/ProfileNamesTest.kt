package ds.cooltool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileNamesTest {
    @Test
    fun copyNamesSkipTakenNamesCaseInsensitively() {
        assertEquals("Everyday2", uniqueCopyName("Everyday", listOf("Everyday")))
        assertEquals("Everyday3", uniqueCopyName("Everyday", listOf("Everyday", "everyday2")))
    }

    @Test
    fun copyNamesIncrementTheTrailingIndexAndSkipOccupiedIndices() {
        assertEquals("Май3", uniqueCopyName("Май2", listOf("Май2")))
        assertEquals("Май4", uniqueCopyName("Май2", listOf("Май2", "май3")))
        assertEquals("Май10", uniqueCopyName("Май9", listOf("Май9")))
        assertEquals("Май3", uniqueCopyName("Май002", listOf("Май002")))
        assertEquals("123456789012345678901", uniqueCopyName("123456789012345678900", emptyList()))
    }

    @Test
    fun copyNamesStayWithinTheLimit() {
        val long = "x".repeat(80)
        val copy = uniqueCopyName(long, listOf(long))
        assertTrue(copy.length <= 80)
        assertEquals("x".repeat(79) + "2", copy)
    }
}
