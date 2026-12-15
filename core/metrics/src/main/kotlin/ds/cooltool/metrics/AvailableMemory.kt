package ds.cooltool.metrics

/** System-wide bytes, not just free pages and not this process's heap. */
data class MemoryFrame(val availableBytes: Long, val totalBytes: Long)

sealed interface AvailableMemory {
    data object Waiting : AvailableMemory
    data object Unavailable : AvailableMemory
    data class Ready(val bytes: Long) : AvailableMemory
}

fun decodeAvailableMemory(frame: MemoryFrame?): AvailableMemory {
    if (frame == null || frame.totalBytes <= 0 || frame.availableBytes !in 0..frame.totalBytes) {
        return AvailableMemory.Unavailable
    }
    return AvailableMemory.Ready(frame.availableBytes)
}

data class MemoryMeasurements(
    val available: AvailableMemory = AvailableMemory.Waiting,
    val used: AvailableMemory = AvailableMemory.Waiting,
    val total: AvailableMemory = AvailableMemory.Waiting,
)

fun decodeMemory(frame: MemoryFrame?): MemoryMeasurements {
    val available = decodeAvailableMemory(frame)
    return if (available is AvailableMemory.Ready && frame != null) {
        MemoryMeasurements(
            available,
            AvailableMemory.Ready(frame.totalBytes - frame.availableBytes),
            AvailableMemory.Ready(frame.totalBytes),
        )
    } else {
        MemoryMeasurements(available, AvailableMemory.Unavailable, AvailableMemory.Unavailable)
    }
}

fun interface MemorySource {
    /** Null if Android could not provide a reading. */
    suspend fun read(): MemoryFrame?
}
