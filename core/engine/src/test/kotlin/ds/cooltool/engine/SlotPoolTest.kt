package ds.cooltool.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SlotPoolTest {
    @Test fun aReadWaitsForAFreeSlotInsteadOfFailing() = runTest {
        val pool = SlotPool(2)
        val first = pool.acquire(); val second = pool.acquire()
        assertEquals(setOf(0, 1), setOf(first, second))
        assertEquals(0, pool.free)
        var third: Int? = null
        val waiting = backgroundScope.launch { third = pool.acquire() }
        runCurrent()
        assertNull(third)
        assertTrue(waiting.isActive)
        pool.release(second)
        runCurrent()
        assertEquals(second, third)
        assertEquals(0, pool.free)
    }

    @Test fun waitersAreServedAndACancelledWaiterTakesNothing() = runTest {
        val pool = SlotPool(1)
        val held = pool.acquire()
        val results = mutableListOf<String>()
        val cancelled = backgroundScope.launch { pool.acquire(); results += "cancelled" }
        val served = backgroundScope.launch { results += "served ${pool.acquire()}" }
        runCurrent()
        cancelled.cancel(); runCurrent()
        pool.release(held); runCurrent()
        assertEquals(listOf("served 0"), results)
        assertEquals(0, pool.free)
        pool.release(0); pool.release(0)
        assertEquals(1, pool.free)
        assertTrue(served.isCompleted)
    }
}
