package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class SensorEnablementTest {
    private val metric = PanelMetric.BatteryLevel

    private fun configured() = PanelAppearance(
        visibleMetrics = setOf(metric), gauges = setOf(metric), charts = listOf(ChartLane(ChartSource.History(metric))),
        gaugeRows = listOf(listOf(metric)), labelRows = listOf(listOf(metric)),
        palette = PanelPalette(sensors = mapOf(metric to SensorPalette(text = 0L, alert = 0x80443322L))),
    )

    @Test fun masterSwitchRetainsLabelGaugeAndChartAndCanDisableLastSensor() {
        val original = configured()
        val disabled = original.withSensorEnabled(metric, false)
        assertEquals(original, disabled.copy(disabledMetrics = emptySet()))
        assertTrue(disabled.requestedMetrics.isEmpty())
        assertTrue(disabled.samplingIntervals(SamplingSettings()).isEmpty())
        // The panel keeps a disabled sensor's slots (shown as "—") so the layout matches the editor.
        assertEquals(setOf(metric), disabled.visibleMetrics)
        assertEquals(setOf(metric), disabled.gauges)
        assertEquals(listOf(listOf(metric)), disabled.rows(false))
        assertEquals(listOf(listOf(metric)), disabled.rows(true))
        assertEquals(original, disabled.withSensorEnabled(metric, true))
        assertEquals(original.charts, disabled.charts)
        val spectrum = original.withChartAdded(ChartSource.Equalizer)
        val silent = spectrum.withSensorEnabled(PanelMetric.Audio, false)
        assertEquals(spectrum.charts, silent.charts)
        assertFalse(silent.hasEqualizer || silent.hasAudio)
        assertEquals(spectrum, silent.withSensorEnabled(PanelMetric.Audio, true))
    }

    @Test fun layoutSelectionRestoresOtherPresentationWithoutOverwritingColorsOrOrder() {
        val original = configured().copy(charts = emptyList())
        val disabled = original.withSensorEnabled(metric, false)
        assertEquals(original, disabled.withVisibility(metric, true))
        assertEquals(original, disabled.withGauge(metric, true))
        val withoutLabel = disabled.withVisibility(metric, false)
        assertTrue(metric in withoutLabel.disabledMetrics)
        assertEquals(original, withoutLabel.withVisibility(metric, true))
        val inherited = original.copy(palette = PanelPalette(text = 0L, alert = 0x80112233L))
        assertEquals(inherited, inherited.withSensorEnabled(metric, false).withVisibility(metric, true))
        assertEquals(inherited, inherited.withSensorEnabled(metric, false).withGauge(metric, true))
        val hidden = PanelAppearance().withSensorEnabled(PanelMetric.Clock, false)
        assertEquals(PanelAppearance(), hidden.withSensorEnabled(PanelMetric.Clock, true))
    }

    @Test fun removingTheLastCardDisablesTheSensorWhenThereIsNoChart() {
        val both = configured().copy(charts = emptyList())
        val gaugeOnly = both.withVisibility(metric, false)
        assertFalse(metric in gaugeOnly.disabledMetrics)
        assertTrue(gaugeOnly.charts.isEmpty())
        val removed = gaugeOnly.withGauge(metric, false)
        assertTrue(metric in removed.disabledMetrics)
        assertTrue(removed.charts.isEmpty())
        assertTrue(removed.visibleMetrics.isEmpty() && removed.gauges.isEmpty())
        assertTrue(removed.samplingIntervals(SamplingSettings()).isEmpty())
        val labelOnly = both.withGauge(metric, false)
        assertFalse(metric in labelOnly.disabledMetrics)
        assertTrue(metric in labelOnly.withVisibility(metric, false).disabledMetrics)
        assertFalse(metric in removed.withSensorEnabled(metric, true).disabledMetrics)
        assertTrue(removed.withSensorEnabled(metric, true).visibleMetrics.isEmpty())
    }

    @Test fun removingBothCardsKeepsChartOnlySensorsEnabledAndSampling() {
        val custom = CustomSensor(PanelMetric.newCustom(), "Custom", "C", MetricUnit.Percent)
        for (id in listOf(metric, custom.id)) {
            val original = configured().copy(registry = SensorRegistry(listOf(custom)),
                order = PanelMetric.entries + custom.id,
                visibleMetrics = setOf(id), gauges = setOf(id), charts = listOf(ChartLane(ChartSource.History(id))))
            val selected = original.withChartRemoved(0).withSensorEnabled(id, false).withChartAdded(ChartSource.History(id))
            assertFalse(id in selected.disabledMetrics)
            assertEquals(id, selected.historyMetrics.firstOrNull())
            for (chartOnly in listOf(
                original.withVisibility(id, false).withGauge(id, false),
                original.withGauge(id, false).withVisibility(id, false),
            )) {
                assertFalse(id in chartOnly.disabledMetrics)
                assertEquals(id, chartOnly.historyMetrics.firstOrNull())
                assertEquals(setOf(id), chartOnly.requestedMetrics)
                assertTrue(id in chartOnly.samplingIntervals(SamplingSettings()))
            }
        }
    }

    @Test fun selectingChartEnablesItsSensorAndReleasesUnusedPreviousSource() {
        val next = PanelMetric.BatteryTemperature
        val initial = configured().copy(visibleMetrics = emptySet(), gauges = emptySet())
            .withSensorEnabled(next, false)
        val changed = initial.withChartSource(0, ChartSource.History(next))
        assertEquals(listOf(next), changed.historyMetrics)
        assertFalse(next in changed.disabledMetrics)
        assertTrue(metric in changed.disabledMetrics)
        assertEquals(setOf(next), changed.requestedMetrics)
        val cleared = changed.withChartRemoved(0)
        assertTrue(next in cleared.disabledMetrics)
        assertTrue(cleared.requestedMetrics.isEmpty())
        val reselected = cleared.withChartAdded(ChartSource.History(next))
        assertFalse(next in reselected.disabledMetrics)
        assertEquals(listOf(next), reselected.historyMetrics)
    }

    @Test fun changingChartPreservesSensorsStillUsedByEitherCardKind() {
        val next = PanelMetric.BatteryTemperature
        for (style in listOf(configured().withGauge(metric, false), configured().withVisibility(metric, false))) {
            for (changed in listOf(style.withChartSource(0, ChartSource.History(next)), style.withChartRemoved(0),
                style.withChartSource(0, ChartSource.Equalizer))) {
                assertFalse(metric in changed.disabledMetrics)
            }
        }
    }

    @Test fun equalizerDoesNotCountAsSensorChartUsage() {
        val initial = configured().copy(visibleMetrics = emptySet(), gauges = emptySet())
        val equalizer = initial.withChartSource(0, ChartSource.Equalizer)
        assertTrue(equalizer.hasEqualizer)
        assertTrue(equalizer.historyMetrics.isEmpty())
        assertTrue(metric in equalizer.disabledMetrics)
        val beside = configured().withChartAdded(ChartSource.Equalizer).withChartRemoved(0)
        assertTrue(metric in beside.withVisibility(metric, false).withGauge(metric, false).disabledMetrics)
    }

    @Test fun schemaElevenRoundTripsSwitchesAndRememberedLayoutAndRejectsDowngrading() {
        val profile = PanelProfile("one", "Everyday", content = ProfileContent(
            configured().withSensorEnabled(metric, false)))
        val collection = ProfileCollection("one", listOf(profile))
        val encoded = ProfileCodec.export(profile)
        assertEquals(profile.content, ProfileCodec.decode(encoded).content)
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertTrue(ProfileCodec.decode(ProfileCodec.export(profile.copy(
            content = ProfileContent(configured())))).content.appearance.disabledMetrics.isEmpty())
    }

    @Test fun customDisabledIdsAreRemappedAndAtomicallyRemoved() {
        val id = PanelMetric.newCustom()
        val content = ProfileContent().addCustomSensor(CustomSensor(id, "Example", "X", MetricUnit.Text))
            .let { it.copy(appearance = it.appearance.withSensorEnabled(id, false)) }
        val duplicate = content.withFreshCustomIds()
        val fresh = duplicate.appearance.registry.customSensors.single().id
        assertNotEquals(id, fresh)
        assertEquals(setOf(fresh), duplicate.appearance.disabledMetrics)
        assertTrue(content.deleteCustomSensor(id).appearance.disabledMetrics.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(disabledMetrics = setOf(id))
        }
    }
}
