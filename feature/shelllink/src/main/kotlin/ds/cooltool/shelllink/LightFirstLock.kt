package ds.cooltool.shelllink

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * A mutual-exclusion lock with two waiting lines for the single helper connection. Light requests
 * (built-in reads, ping, stop) are served before any waiting program run; each line is first come,
 * first served. A holder is never interrupted, so a light request waits for at most the run in
 * flight. Runs are served whenever no light request is waiting.
 */
internal class LightFirstLock {
    private val guard = Any()
    private var held = false
    private val light = ArrayDeque<CompletableDeferred<Unit>>()
    private val runs = ArrayDeque<CompletableDeferred<Unit>>()

    suspend fun lock(isLight: Boolean) {
        val waiter = synchronized(guard) {
            if (!held) {
                held = true
                null
            } else CompletableDeferred<Unit>().also { (if (isLight) light else runs).addLast(it) }
        } ?: return
        try {
            waiter.await()
        } catch (cancelled: CancellationException) {
            val handedOver = synchronized(guard) { !light.remove(waiter) && !runs.remove(waiter) }
            // The lock was already handed to this waiter: pass it on instead of leaking it.
            if (handedOver) unlock()
            throw cancelled
        }
    }

    fun unlock() {
        val next = synchronized(guard) {
            val next = light.removeFirstOrNull() ?: runs.removeFirstOrNull()
            if (next == null) held = false
            next
        }
        next?.complete(Unit)
    }

    suspend inline fun <T> withLock(isLight: Boolean = true, block: () -> T): T {
        lock(isLight)
        try {
            return block()
        } finally {
            unlock()
        }
    }
}
