package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class AvailableMemoryTest {
    @Test
    fun preservesSystemAvailableBytesAndZero() {
        val mib = 1_048_576L
        assertEquals(AvailableMemory.Ready(3072 * mib), decodeAvailableMemory(MemoryFrame(3072 * mib, 8192 * mib)))
        assertEquals(AvailableMemory.Ready(0), decodeAvailableMemory(MemoryFrame(0, 8192 * mib)))
    }

    @Test
    fun refusesMissingAndInconsistentMemoryFrames() {
        listOf(null, MemoryFrame(0, 0), MemoryFrame(0, -1), MemoryFrame(-1, 8), MemoryFrame(9, 8))
            .forEach { assertEquals(AvailableMemory.Unavailable, decodeAvailableMemory(it)) }
    }
}
