package ds.cooltool.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelRecoveryLoopTest {
    private class Fixture {
        var interactive = true
        var locked = false
        var attached = false
        var reconciliations = 0
        val pending = mutableListOf<Runnable>()
        val loop = PanelRecoveryLoop(
            post = { task, delay ->
                assertEquals(2_000L, delay)
                pending.add(task)
            },
            cancel = { pending.remove(it); Unit },
            isInteractive = { interactive },
            reconcile = {
                reconciliations++
                attached = interactive && !locked
            },
        )

        fun tick() = pending.removeAt(0).run()
    }

    @Test fun screenOnBeforeInteractiveGetsDelayedRecheck() {
        val f = Fixture()
        f.interactive = false
        f.loop.start()
        f.tick()
        assertTrue(f.pending.isEmpty())
        f.loop.signal() // SCREEN_ON, before PowerManager reflects the change.
        assertFalse(f.attached)
        f.interactive = true
        f.tick()
        assertTrue(f.attached)
        assertEquals(1, f.pending.size)
    }

    @Test fun unlockWithoutUserPresentBroadcastRecovers() {
        val f = Fixture()
        f.locked = true
        f.loop.start()
        assertFalse(f.attached)
        f.tick()
        f.locked = false // No further screen broadcast.
        f.tick()
        assertTrue(f.attached)
    }

    @Test fun lostHostIsRepairedWhileInteractive() {
        val f = Fixture()
        f.loop.start()
        f.attached = false
        f.tick()
        assertTrue(f.attached)
    }

    @Test fun screenOffSuspendsAndStopsPolling() {
        val f = Fixture()
        f.loop.start()
        f.interactive = false
        f.loop.signal()
        assertFalse(f.attached)
        f.tick()
        assertTrue(f.pending.isEmpty())
    }

    @Test fun stopCancelsPendingWorkAndLateSignalsCannotRestart() {
        val f = Fixture()
        f.loop.start()
        val alreadyDispatched = f.pending.single()
        f.loop.stop()
        f.loop.signal()
        alreadyDispatched.run()
        assertTrue(f.pending.isEmpty())
        assertEquals(1, f.reconciliations)
    }

    @Test fun repeatedSignalsKeepOnlyOnePendingCheck() {
        val f = Fixture()
        repeat(10) { f.loop.start(); f.loop.signal() }
        assertEquals(1, f.pending.size)
    }

    @Test fun terminalFailureDuringReconcileDoesNotRearm() {
        val pending = mutableListOf<Runnable>()
        lateinit var loop: PanelRecoveryLoop
        loop = PanelRecoveryLoop(
            post = { task, _ -> pending.add(task); Unit },
            cancel = { pending.remove(it); Unit },
            isInteractive = { true },
            reconcile = { loop.stop() },
        )
        loop.start()
        assertTrue(pending.isEmpty())
    }
}
