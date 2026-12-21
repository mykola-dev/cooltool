package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class AudioScaleTest {
    @Test fun decibelsAndPercentConvertBothWays() {
        assertEquals(100.0, dbfsPercent(0.0), 1e-9)
        assertEquals(0.1, dbfsPercent(-60.0), 1e-9)
        assertEquals(-20.0, percentDbfs(10.0), 1e-9)
        assertEquals(Double.NEGATIVE_INFINITY, percentDbfs(0.0), 0.0)
    }

    @Test fun audioGaugeFillsByDecibelsWithAnAdjustableRange() {
        val policy = scalePolicy(PanelMetric.Audio)!!
        assertTrue(policy.adjustable && policy.logarithmicGauge && policy.fixedMinimum == null)
        assertEquals(AudioLevelRange, autoPlotRange(PanelMetric.Audio, emptyMap()))
        // −30 dBFS is halfway between −60 and 0 dBFS; a linear gauge would show 3%.
        assertEquals(.5, gaugeFillFraction(dbfsPercent(-30.0), AudioLevelRange, false, logarithmic = true)!!, 1e-9)
        assertEquals(0.0, gaugeFillFraction(0.0, AudioLevelRange, false, logarithmic = true)!!, 0.0)
        assertEquals(1.0, gaugeFillFraction(150.0, AudioLevelRange, false, logarithmic = true)!!, 0.0)
        // Ranges starting at zero stay linear.
        assertEquals(.25, gaugeFillFraction(25.0, PlotRange(0.0, 100.0), false, logarithmic = true)!!, 1e-9)
        assertTrue(alertStops(PanelMetric.Audio, AudioLevelRange, MetricUnit.Percent).size > 10)
    }

    @Test fun dbfsUnitAndAudioRangeSurviveSaveAndExport() {
        val range = PlotRange(dbfsPercent(-72.0), dbfsPercent(-6.0))
        val style = PanelAppearance(displayUnits = mapOf(PanelMetric.Audio to DisplayUnit.Dbfs),
            ranges = mapOf(PanelMetric.Audio to range))
        assertEquals(listOf(null, DisplayUnit.Dbfs), displayUnitOptions(PanelMetric.Audio))
        val profile = PanelProfile("audio", "Audio", content = ProfileContent(appearance = style))
        val saved = ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance
        assertEquals(DisplayUnit.Dbfs, saved.displayUnits[PanelMetric.Audio])
        assertEquals(range, saved.ranges[PanelMetric.Audio])
    }
}
