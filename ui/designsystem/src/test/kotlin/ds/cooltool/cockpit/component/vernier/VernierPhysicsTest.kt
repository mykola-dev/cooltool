package ds.cooltool.cockpit.component.vernier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VernierPhysicsTest {
    private val px = 16f

    @Test
    fun dragRightLowersValueByWholeSteps() {
        val p = VernierPhysics(VernierRange(0f, 100f), 1f, 50f)
        p.drag(dxPx = 32f, dtMillis = 16f, pxPerStep = px)
        assertEquals(48f, p.value)
        p.drag(dxPx = -64f, dtMillis = 16f, pxPerStep = px)
        assertEquals(52f, p.value)
    }

    @Test
    fun rubberBandDampsBeyondBoundButValueStaysInRange() {
        val p = VernierPhysics(VernierRange(0f, 10f), 1f, 0f)
        p.drag(dxPx = 160f, dtMillis = 16f, pxPerStep = px) // would be −10 steps
        assertEquals(-3f, p.position, 1e-4f)
        assertEquals(0f, p.value)
        val release = p.release(reducedMotion = false)
        assertEquals(VernierPhysics.Release.SettleTo(0f, hitBound = true), release)
    }

    @Test
    fun slowReleaseSnapsToNearestStep() {
        val p = VernierPhysics(VernierRange(0f, 100f), 1f, 10f)
        p.drag(dxPx = -7f, dtMillis = 1000f, pxPerStep = px) // +0.4375, very slow
        val release = p.release(reducedMotion = false)
        assertEquals(VernierPhysics.Release.SettleTo(10f, hitBound = false), release)
    }

    @Test
    fun fastReleaseFlingsAndDecaysToAStep() {
        val p = VernierPhysics(VernierRange(null, null), 1f, 0f)
        p.drag(dxPx = -160f, dtMillis = 16f, pxPerStep = px)
        assertEquals(VernierPhysics.Release.Fling, p.release(reducedMotion = false))
        var frame: VernierPhysics.FlingFrame = VernierPhysics.FlingFrame.Running
        var frames = 0
        while (frame == VernierPhysics.FlingFrame.Running && frames < 10_000) {
            frame = p.fling(16f); frames++
        }
        frame as VernierPhysics.FlingFrame.Stopped
        assertTrue(frame.target > 10f)
        assertEquals(frame.target, p.quantize(frame.target))
        assertTrue(!frame.hitBound)
    }

    @Test
    fun flingStopsAtBoundWithShake() {
        val p = VernierPhysics(VernierRange(0f, 20f), 1f, 5f)
        p.drag(dxPx = -80f, dtMillis = 16f, pxPerStep = px) // to 10, fast
        assertEquals(VernierPhysics.Release.Fling, p.release(reducedMotion = false))
        var frame: VernierPhysics.FlingFrame = VernierPhysics.FlingFrame.Running
        while (frame == VernierPhysics.FlingFrame.Running) frame = p.fling(16f)
        assertEquals(VernierPhysics.FlingFrame.Stopped(20f, hitBound = true), frame)
        assertEquals(20f, p.value)
    }

    @Test
    fun reducedMotionNeverFlings() {
        val p = VernierPhysics(VernierRange(null, null), 1f, 0f)
        p.drag(dxPx = -160f, dtMillis = 16f, pxPerStep = px)
        assertTrue(p.release(reducedMotion = true) is VernierPhysics.Release.SettleTo)
    }

    @Test
    fun fractionalStepsDoNotDrift() {
        val p = VernierPhysics(VernierRange(0f, 4f), .1f, 0f)
        repeat(3) { p.drag(dxPx = -px, dtMillis = 16f, pxPerStep = px) }
        assertEquals(.3f, p.value)
        assertEquals(1, VernierPhysics.decimalsOf(.1f))
        assertEquals(0, VernierPhysics.decimalsOf(100f))
        assertEquals(2, VernierPhysics.decimalsOf(.25f))
    }

    @Test
    fun jumpClampsExternalValues() {
        val p = VernierPhysics(VernierRange(1f, 12f), 1f, 5f)
        p.jumpTo(40f)
        assertEquals(12f, p.value)
    }
}
