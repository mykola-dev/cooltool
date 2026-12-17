package ds.cooltool.metrics

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class EqualizerTest {
    @Test fun playbackAltProfilesKeepIndependentFftAndRequireNewSchema() {
        for (size in EqualizerFftSizes) {
            val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.Equalizer)), equalizerSource = EqualizerSource.PlaybackAlt,
                equalizerFftSize = 2048, equalizerPlaybackFftSize = size)
            val profile = PanelProfile("alt", "Alt", content = ProfileContent(style))
            val document = ProfileCodec.export(profile)
            assertEquals(style, ProfileCodec.decode(document).content.appearance)
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(equalizerPlaybackFftSize = 1024) }
        val legacy = PanelAppearance(equalizerSource = EqualizerSource.Microphone, equalizerFftSize = 8192)
        val restored = ProfileCodec.decode(ProfileCodec.export(PanelProfile("old", "Old", content = ProfileContent(legacy)))).content.appearance
        assertEquals(EqualizerSource.Microphone, restored.equalizerSource)
        assertEquals(8192, restored.equalizerFftSize)
        assertEquals(4096, restored.equalizerPlaybackFftSize)
        assertEquals(EqualizerSource.Playback, PanelAppearance().equalizerSource)
    }

    @Test fun pcmFftSupportsAllPlannedWindowsWithKnownToneAndSilence() {
        for (size in EqualizerFftSizes) {
            val pcm = FloatArray(size) { (.5 * sin(2 * PI * 64 * it / size)).toFloat() }
            val power = microphonePower(pcm)
            assertEquals(size / 2 + 1, power.size)
            assertEquals(64, power.indices.maxBy { power[it] })
            assertEquals(.25f, power[64], .002f)
            assertTrue(microphonePower(FloatArray(size)).all { it == 0f })
        }
    }
    private fun tone(bin: Int) = FloatArray(1024) { (.5 * sin(2 * PI * bin * it / 1024)).toFloat() }
    private fun frame(power: List<Float>) = EqualizerFrame(EqualizerSource.Microphone, EqualizerState.Ready, power, 44_100)

    @Test fun microphoneFftFindsKnownToneWithCorrectAmplitude() {
        val power = microphonePower(tone(24))
        assertEquals(24, power.indices.maxBy { power[it] })
        assertEquals(.25f, power[24], .002f)
    }

    @Test fun bassIsLeftOfTrebleAndSilenceIsFiniteZero() {
        val low = spectrumBars(frame(microphonePower(tone(4))), 32)
        val high = spectrumBars(frame(microphonePower(tone(200))), 32)
        assertTrue(low.indices.maxBy { low[it] } < high.indices.maxBy { high[it] })
        assertTrue(spectrumBars(frame(microphonePower(FloatArray(1024))), 500).all { it == 0f })
        assertTrue(spectrumBars(frame(List(513) { Float.NaN }), 512).all { it == 0f })
    }

    @Test fun packedVisualizerFftHandlesSignedValuesAndSpecialBins() {
        val raw = ByteArray(8)
        raw[0] = 64; raw[1] = -64; raw[4] = -128
        val power = visualizerPower(raw)
        assertEquals(.25f, power[0], 0f)
        assertEquals(.25f, power[4], 0f)
        assertEquals(1f, power[2], 0f)
        assertEquals(0f, power[1], 0f)
    }

    @Test fun noSpectrumForUnavailableFrameOrTinyCanvas() {
        assertTrue(spectrumBars(frame(List(513) { 1f }), 0).isEmpty())
        assertTrue(spectrumBars(frame(List(513) { 1f }).copy(state = EqualizerState.Unavailable), 32).isEmpty())
        assertTrue(spectrumBars(frame(listOf(1f, 1f)), 1).single().isFinite())
        assertThrows(IllegalArgumentException::class.java) { microphonePower(FloatArray(100)) }
    }

    @Test fun equalizerLaneRequestsNoSensorOrCadence() {
        val style = PanelAppearance(visibleMetrics = emptySet(), charts = listOf(ChartLane(ChartSource.Equalizer)))
        assertTrue(style.hasChart && style.hasEqualizer)
        assertTrue(style.historyMetrics.isEmpty())
        assertTrue(style.samplingIntervals(SamplingSettings()).isEmpty())
        assertTrue(style.requestedMetrics.isEmpty())
        val mixed = style.withChartAdded(ChartSource.History(PanelMetric.CpuSystem))
        assertEquals(listOf(PanelMetric.CpuSystem), mixed.historyMetrics)
        assertEquals(setOf(PanelMetric.CpuSystem), mixed.samplingIntervals(SamplingSettings()).keys)
    }

    @Test fun localAndPortableProfilesRetainEqSourceBesideAHistoryLane() {
        val style = PanelAppearance(visibleMetrics = emptySet(), charts = listOf(ChartLane(ChartSource.History(PanelMetric.MemoryAvailable)),
            ChartLane(ChartSource.Equalizer)), equalizerSource = EqualizerSource.Microphone)
        val profile = PanelProfile("eq", "Music", content = ProfileContent(appearance = style))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertEquals(style, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
    }

    @Test fun previousProfilesRetainTheirHistoryChoiceWithEqOff() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.History(PanelMetric.BatteryLevel))))
        val restored = ProfileCodec.decode(ProfileCodec.export(PanelProfile("old", "Old", content = ProfileContent(style)))).content.appearance
        assertEquals(style, restored)
        assertFalse(restored.hasEqualizer)
        assertEquals(EqualizerSource.Playback, restored.equalizerSource)
    }

    @Test fun equalizerRetainsMainTypographyGaugeAndRedrawSettings() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.Equalizer)), equalizerSource = EqualizerSource.Microphone,
            font = PanelFont.entries.first { it != PanelFont.System }, cornerRadiusDp = 8f,
            chartMillis = 1500, textSpacingDp = 9,
            gaugeWidths = mapOf(PanelMetric.BatteryLevel to 1f))
        val profile = PanelProfile("merged", "Merged", content = ProfileContent(style))
        val encoded = ProfileCodec.export(profile)
        assertEquals(profile.content, ProfileCodec.decode(encoded).content)
        val original = profile.copy(content = profile.content.copy(appearance = style.copy(charts = emptyList(),
            equalizerSource = EqualizerSource.Playback)))
    }

    @Test fun slopeAddsThreeDecibelsPerOctaveAndKeepsOneKhzReference() {
        fun peak(bin: Int, slope: Int): Float {
            val power = MutableList(513) { 0f }.apply { this[bin] = .0001f }
            val input = frame(power).copy(sampleRateHz = 32_000)
            return spectrumBars(input, 128, slopeTenthsDb = slope).max()
        }
        assertEquals(peak(32, 0), peak(32, 30), .00001f) // 1 kHz
        assertEquals(3f, (peak(64, 30) - peak(64, 0)) * 80, .0001f)
        assertEquals(-3f, (peak(16, 30) - peak(16, 0)) * 80, .0001f)
        assertEquals(4.5f, (peak(64, 45) - peak(64, 0)) * 80, .0001f)
    }

    @Test fun threeDbSlopeFlattensMatchingPinkSpectrum() {
        val power = (0..4096).map { bin ->
            if (bin == 0) 0f else (.00001 * 10.0.pow(
                -3.0 * kotlin.math.log2(bin * 44_100.0 / 8192 / 1000) / 10)).toFloat()
        }
        val bars = spectrumBars(frame(power), 64)
        assertEquals(bars.min(), bars.max(), .00001f)
    }

    @Test fun selectedBoundsExcludeOutOfBandTonesAndRespectNyquist() {
        val input = frame(MutableList(513) { 0f }.apply { this[4] = .01f }).copy(sampleRateHz = 32_000)
        assertTrue(spectrumBars(input, 64).any { it > 0f }) // 125 Hz
        assertTrue(spectrumBars(input, 64, minimumHz = 1000).all { it == 0f })
        assertTrue(spectrumBars(input, 64, maximumHz = 80).all { it == 0f })
        assertTrue(spectrumBars(input, 64, minimumHz = 17_000).isEmpty())
    }

    @Test fun spectrumSettingsRoundTripLocallyAndPortably() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.Equalizer)), equalizerMinimumHz = 40,
            equalizerMaximumHz = 16_000, equalizerSlopeTenthsDb = 45,
            equalizerFftSize = 8192, equalizerMillis = 225)
        val profile = PanelProfile("spectrum", "Spectrum", content = ProfileContent(style))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        assertThrows(IllegalArgumentException::class.java) { style.copy(equalizerSlopeTenthsDb = 46) }
        assertThrows(IllegalArgumentException::class.java) { style.copy(equalizerMinimumHz = 16_000) }
    }

    @Test fun decayPersistsPerProfileAndOldProfilesHaveNoDecay() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.Equalizer)), equalizerDecayMillis = 1000)
        val profile = PanelProfile("decay", "Decay", content = ProfileContent(style))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        val old = ProfileCodec.export(profile.copy(content = ProfileContent(style.copy(equalizerDecayMillis = 0))))
        assertEquals(0, ProfileCodec.decode(old).content.appearance.equalizerDecayMillis)
        assertThrows(IllegalArgumentException::class.java) { style.copy(equalizerDecayMillis = -1) }
        assertThrows(IllegalArgumentException::class.java) { style.copy(equalizerDecayMillis = 3001) }
    }

    @Test fun extendedDecayAndNewDefaultPreserveExistingChoices() {
        assertEquals(1000, PanelAppearance.fresh().equalizerDecayMillis)
        listOf(0, 50, 1000, 1050, 3000).forEach { millis ->
            val profile = PanelProfile("decay", "Decay", content = ProfileContent(
                PanelAppearance(equalizerDecayMillis = millis)))
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
            val document = ProfileCodec.export(profile)
            assertEquals(millis, ProfileCodec.decode(document).content.appearance.equalizerDecayMillis)
            if (millis > 1000) {
            }
        }
    }

}
