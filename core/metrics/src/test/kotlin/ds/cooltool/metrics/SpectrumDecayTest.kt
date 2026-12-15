package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class SpectrumDecayTest {
    @Test fun threeSecondReleaseUsesTheFullExtendedDuration() {
        val decay = SpectrumDecay()
        decay.update(listOf(1f), 0, 3000)
        decay.update(listOf(0f), 0, 3000)
        assertEquals(.5f, decay.update(listOf(0f), 1_500_000_000, 3000).single(), .00001f)
        assertEquals(0f, decay.update(listOf(0f), 3_000_000_000, 3000).single(), .00001f)
    }

    @Test fun zeroDecayReturnsCurrentFrameImmediately() {
        val decay = SpectrumDecay()
        assertEquals(listOf(1f), decay.update(listOf(1f), 0, 0))
        assertEquals(listOf(0f), decay.update(listOf(0f), 1, 0))
    }

    @Test fun attackIsImmediateAndReleaseUsesElapsedTime() {
        val decay = SpectrumDecay()
        decay.update(listOf(1f), 0, 1000)
        assertEquals(listOf(1f), decay.update(listOf(0f), 0, 1000))
        assertEquals(.75f, decay.update(listOf(0f), 250_000_000, 1000).single(), .00001f)
        assertEquals(.5f, decay.update(listOf(0f), 500_000_000, 1000).single(), .00001f)
        assertEquals(.9f, decay.update(listOf(.9f), 600_000_000, 1000).single(), 0f)
    }

    @Test fun elapsedTimeNotNumberOfFramesControlsRelease() {
        fun released(times: List<Long>): Float {
            val decay = SpectrumDecay()
            decay.update(listOf(1f), 0, 1000)
            decay.update(listOf(0f), 0, 1000)
            times.forEach { decay.update(listOf(0f), it, 1000) }
            return decay.update(listOf(0f), 500_000_000, 1000).single()
        }
        assertEquals(released(listOf(100_000_000, 200_000_000, 300_000_000)),
            released(listOf(250_000_000)), .00001f)
    }

    @Test fun settledIdleTimeDoesNotSkipTheNextRelease() {
        val decay = SpectrumDecay()
        decay.update(listOf(1f), 0, 1000)
        assertEquals(1f, decay.update(listOf(0f), 10_000_000_000, 1000).single(), 0f)
        assertEquals(.5f, decay.update(listOf(0f), 10_500_000_000, 1000).single(), .00001f)
        assertEquals(0f, decay.update(listOf(0f), 11_000_000_000, 1000).single(), 0f)
    }

    @Test fun releaseStopsAtNewLevelAndMissingFramesClearOldPeaks() {
        val decay = SpectrumDecay()
        decay.update(listOf(.5f), 0, 1000)
        decay.update(listOf(.25f), 0, 1000)
        assertEquals(.25f, decay.update(listOf(.25f), 500_000_000, 1000).single(), 0f)
        assertTrue(decay.update(emptyList(), 600_000_000, 1000).isEmpty())
        assertEquals(listOf(.1f), decay.update(listOf(.1f), 700_000_000, 1000))
    }

    @Test fun invalidValuesAndChangedGeometryCannotRetainOldBars() {
        val decay = SpectrumDecay()
        decay.update(listOf(1f), 0, 1000)
        assertEquals(listOf(0f, 1f), decay.update(listOf(Float.NaN, 2f), 1, 1000))
        assertThrows(IllegalArgumentException::class.java) { decay.update(listOf(0f), 2, 3001) }
    }
}
