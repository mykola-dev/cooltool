package ds.cooltool.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryMeasurementsTest {
    @Test
    fun derivesUsedAndTotalFromTheSameSampleIncludingRealZero() {
        assertEquals(
            MemoryMeasurements(AvailableMemory.Ready(300), AvailableMemory.Ready(500), AvailableMemory.Ready(800)),
            decodeMemory(MemoryFrame(300, 800)),
        )
        assertEquals(AvailableMemory.Ready(0), decodeMemory(MemoryFrame(800, 800)).used)
        assertEquals(AvailableMemory.Ready(800), decodeMemory(MemoryFrame(0, 800)).used)
        assertEquals(AvailableMemory.Ready(Long.MAX_VALUE), decodeMemory(MemoryFrame(0, Long.MAX_VALUE)).used)
    }

    @Test
    fun rejectsInvalidFramesAsAWhole() {
        listOf(null, MemoryFrame(-1, 800), MemoryFrame(801, 800), MemoryFrame(0, 0), MemoryFrame(0, -1))
            .forEach {
                assertEquals(
                    MemoryMeasurements(
                        AvailableMemory.Unavailable, AvailableMemory.Unavailable, AvailableMemory.Unavailable,
                    ),
                    decodeMemory(it),
                )
            }
    }
}
