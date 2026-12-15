package ds.cooltool.shelllink

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LightFirstLockTest {
    @Test fun aLightReadQueuedBehindSeveralRunsWaitsOnlyForTheRunInFlight() = runBlocking {
        val lock = LightFirstLock()
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val inFlight = async(start = CoroutineStart.UNDISPATCHED) {
            lock.withLock(isLight = false) { order += "run1"; release.await() }
        }
        val queued = listOf("run2", "run3", "run4").map { name ->
            async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = false) { order += name } }
        }
        val light = async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = true) { order += "light" } }
        release.complete(Unit)
        (listOf(inFlight, light) + queued).forEach { it.await() }
        assertEquals(listOf("run1", "light", "run2", "run3", "run4"), order)
    }

    @Test fun eachLineIsFirstComeFirstServedAndRunsProceedWithoutLightReads() = runBlocking {
        val lock = LightFirstLock()
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val holder = async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = true) { release.await() } }
        val jobs = listOf("run-a" to false, "light-a" to true, "run-b" to false, "light-b" to true).map { (name, light) ->
            async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(light) { order += name } }
        }
        release.complete(Unit)
        holder.await()
        jobs.forEach { it.await() }
        assertEquals(listOf("light-a", "light-b", "run-a", "run-b"), order)
        // Idle again: a run is served at once.
        lock.withLock(isLight = false) { order += "run-c" }
        assertEquals("run-c", order.last())
    }

    @Test fun aCancelledWaiterNeverBlocksTheOthers() = runBlocking {
        val lock = LightFirstLock()
        val release = CompletableDeferred<Unit>()
        val holder = async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = false) { release.await() } }
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = true) { } }
        val next = async(start = CoroutineStart.UNDISPATCHED) { lock.withLock(isLight = false) { "served" } }
        cancelled.cancelAndJoin()
        release.complete(Unit)
        holder.await()
        assertEquals("served", next.await())
    }
}
