package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class AudioLevelTest {
    @Test fun rmsAndPeakUseUnwindowedDigitalAmplitude() {
        val level = audioLevel(floatArrayOf(1f, -1f, 0f, 0f))
        assertEquals(kotlin.math.sqrt(.5).toFloat(), level.rms, .00001f)
        assertEquals(1f, level.peak, 0f)
        assertEquals(AudioLevel(0f, 0f), audioLevel(FloatArray(128)))
        assertThrows(IllegalArgumentException::class.java) { audioLevel(floatArrayOf(Float.NaN)) }
    }

    @Test fun nativePlaybackMeasurementsRetainMixLevelsAboveFullScale() {
        assertEquals(.1f, visualizerLevel(-2000, 0)!!.rms, .000001f)
        assertEquals(1f, visualizerLevel(-2000, 0)!!.peak, 0f)
        assertTrue(visualizerLevel(300, 600)!!.peak > 1f)
    }

    @Test fun decayHasImmediateAttackLinearReleaseAndReset() {
        val decay = AudioLevelDecay()
        assertEquals(1f, decay.update(1f, 0, 1000), 0f)
        assertEquals(.75f, decay.update(.1f, 250, 1000), 0f)
        assertEquals(.9f, decay.update(.9f, 300, 1000), 0f)
        assertEquals(.1f, decay.update(.1f, 350, 0), 0f)
        decay.reset()
        assertEquals(0f, decay.update(0f, 400, 1000), 0f)
    }
}
