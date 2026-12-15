package ds.cooltool.engine

import kotlinx.coroutines.sync.Semaphore

/**
 * A fixed number of numbered slots (the two custom worker processes). [acquire] suspends until one is
 * free instead of failing, so File and Document reads queue behind each other (`docs/custom-sensors.md`).
 * A quarantined slot stays taken until [release] is called for it, e.g. when its process has died.
 */
class SlotPool(val size: Int) {
    private val permits = Semaphore(size)
    private val taken = BooleanArray(size)

    /** The number of a free slot, waiting for one when all are taken; cancelling the wait takes nothing. */
    suspend fun acquire(): Int {
        permits.acquire()
        synchronized(taken) {
            val slot = taken.indexOfFirst { !it }
            taken[slot] = true
            return slot
        }
    }

    fun release(slot: Int) {
        synchronized(taken) {
            if (!taken[slot]) return
            taken[slot] = false
        }
        permits.release()
    }

    /** How many slots are free right now. */
    val free: Int get() = synchronized(taken) { taken.count { !it } }
}
