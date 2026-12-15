package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class SensorEnablementTest {
    private val metric = PanelMetric.BatteryLevel

    private fun configured() = PanelAppearance(
        visibleMetrics = setOf(metric), gauges = setOf(metric), chart = metric,
        gaugeRows = listOf(listOf(metric)), labelRows = listOf(listOf(metric)),
        palette = PanelPalette(sensors = mapOf(metric to SensorPalette(text = 0L, alert = 0x80443322L))),
    )

    @Test fun masterSwitchRetainsLabelAndGaugeButClearsChartAndCanDisableLastSensor() {
        val original = configured().copy(chart = null)
        val disabled = original.withSensorEnabled(metric, false)
        assertEquals(original, disabled.copy(disabledMetrics = emptySet()))
        assertTrue(disabled.requestedMetrics.isEmpty())
        assertTrue(disabled.samplingIntervals(SamplingSettings()).isEmpty())
        // The panel keeps a disabled sensor's slots (shown as "—") so the layout matches the editor.
        val active = disabled.activePresentation()
        assertEquals(setOf(metric), active.visibleMetrics)
        assertEquals(setOf(metric), active.gauges)
        assertNull(active.chart)
        assertEquals(listOf(listOf(metric)), active.rows(false))
        assertEquals(listOf(listOf(metric)), active.rows(true))
        assertEquals(original, disabled.withSensorEnabled(metric, true))
        assertNull(configured().withSensorEnabled(metric, false).chart)
    }

    @Test fun layoutSelectionRestoresOtherPresentationWithoutOverwritingColorsOrOrder() {
        val original = configured().copy(chart = null)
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
        val both = configured().copy(chart = null)
        val gaugeOnly = both.withVisibility(metric, false)
        assertFalse(metric in gaugeOnly.disabledMetrics)
        assertNull(gaugeOnly.chart)
        val removed = gaugeOnly.withGauge(metric, false)
        assertTrue(metric in removed.disabledMetrics)
        assertNull(removed.chart)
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
                visibleMetrics = setOf(id), gauges = setOf(id), chart = id)
            val selected = original.withSensorEnabled(id, false).withChart(id)
            assertFalse(id in selected.disabledMetrics)
            assertEquals(id, selected.historyMetric)
            for (chartOnly in listOf(
                original.withVisibility(id, false).withGauge(id, false),
                original.withGauge(id, false).withVisibility(id, false),
            )) {
                assertFalse(id in chartOnly.disabledMetrics)
                assertEquals(id, chartOnly.historyMetric)
                assertEquals(setOf(id), chartOnly.requestedMetrics)
                assertTrue(id in chartOnly.samplingIntervals(SamplingSettings()))
            }
        }
    }

    @Test fun selectingChartEnablesItsSensorAndReleasesUnusedPreviousSource() {
        val next = PanelMetric.BatteryTemperature
        val initial = configured().copy(visibleMetrics = emptySet(), gauges = emptySet())
            .withSensorEnabled(next, false)
        val changed = initial.withChart(next)
        assertEquals(next, changed.historyMetric)
        assertFalse(next in changed.disabledMetrics)
        assertTrue(metric in changed.disabledMetrics)
        assertEquals(setOf(next), changed.requestedMetrics)
        val cleared = changed.withChart(null)
        assertTrue(next in cleared.disabledMetrics)
        assertTrue(cleared.requestedMetrics.isEmpty())
        val reselected = changed.withSensorEnabled(next, false).withChart(next)
        assertFalse(next in reselected.disabledMetrics)
        assertEquals(next, reselected.historyMetric)
    }

    @Test fun changingChartPreservesSensorsStillUsedByEitherCardKind() {
        val next = PanelMetric.BatteryTemperature
        for (style in listOf(configured().withGauge(metric, false), configured().withVisibility(metric, false))) {
            for (changed in listOf(style.withChart(next), style.withChart(null), style.withChart(metric, equalizer = true))) {
                assertFalse(metric in changed.disabledMetrics)
            }
        }
    }

    @Test fun equalizerDoesNotCountAsSensorChartUsage() {
        val initial = configured().copy(visibleMetrics = emptySet(), gauges = emptySet())
        val equalizer = initial.withChart(metric, equalizer = true)
        assertTrue(equalizer.equalizer)
        assertNull(equalizer.historyMetric)
        assertTrue(metric in equalizer.disabledMetrics)
        val dormant = configured().copy(equalizer = true)
        assertTrue(metric in dormant.withVisibility(metric, false).withGauge(metric, false).disabledMetrics)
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
