package ds.cooltool.engine

import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class DerivedReadingsTest {
    private val sensor = CustomSensor(title = "Half", shortLabel = "H", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(CustomSourceKind.Derived, pattern = "([0-9.]+)", formula = "x/2", source = PanelMetric.BatteryLevel))
    private val style = PanelAppearance(registry = SensorRegistry(listOf(sensor)))

    @Test fun sameSourceKeepsIndependentRecipesAndFreshTimestampsAcrossGaps() {
        val other = sensor.copy(id = PanelMetric.newCustom(), recipe = sensor.recipe!!.copy(formula = "x*2"))
        val both = PanelAppearance(registry = SensorRegistry(listOf(sensor, other)))
        val derived = DerivedReadings()
        val source = PanelMetric.BatteryLevel
        for (time in listOf(1L, 2L)) {
            val input = mapOf(source to MetricSample.number(10.0, time))
            val output = derived.update(both, input)
            assertEquals(MetricValue.Number(5.0), output[sensor.id]?.value)
            assertEquals(MetricValue.Number(20.0), output[other.id]?.value)
            assertEquals(time, output[other.id]?.sampledAtMillis)
            assertEquals(other.readIdentity(), output[other.id]?.customDefinition)
            assertTrue(derived.update(both, emptyMap()).isEmpty())
            val off = derived.update(both.copy(disabledMetrics = setOf(source)), emptyMap())
            assertEquals(Brief.Disabled, off[other.id]?.brief)
            assertEquals(Brief.Disabled, off[sensor.id]?.brief)
        }
    }

    @Test fun registryReplacementReevaluatesTheSameIdAndDropsRemovedSensors() {
        val derived = DerivedReadings()
        val input = mapOf(PanelMetric.BatteryLevel to MetricSample.number(20.0, 10))
        val original = derived.update(style, input)
        val edited = sensor.copy(recipe = sensor.recipe!!.copy(formula = "x+3"))
        val changed = PanelAppearance(registry = SensorRegistry(listOf(edited)))
        val output = derived.update(changed, input)
        assertEquals(MetricValue.Number(23.0), output[sensor.id]?.value)
        assertEquals(edited.readIdentity(), output[sensor.id]?.customDefinition)
        assertEquals(input, derived.update(PanelAppearance(), input))
        assertEquals(MetricValue.Number(10.0), original[sensor.id]?.value)
        assertEquals(original, derived.update(style, input))
    }

    @Test fun derivedSensorsFollowTheirSourceReading() {
        val derived = DerivedReadings()
        val ready = derived.update(style, mapOf(PanelMetric.BatteryLevel to MetricSample.number(85.0, 7)))[sensor.id]!!
        assertEquals(SampleState.Ready, ready.state)
        assertEquals(MetricValue.Number(42.5), ready.value)
        assertEquals(7L, ready.sampledAtMillis)
        assertEquals(sensor.readIdentity(), ready.customDefinition)
        val stale = derived.update(style, mapOf(PanelMetric.BatteryLevel to
            MetricSample(SampleState.Stale, MetricValue.Number(10.0), "late", 9)))[sensor.id]!!
        assertEquals(SampleState.Stale, stale.state)
        assertEquals(MetricValue.Number(5.0), stale.value)
    }

    @Test fun missingSourceStatesPassThroughAndAnOffSourceIsDisabled() {
        val derived = DerivedReadings()
        assertNull(derived.update(style, emptyMap())[sensor.id])
        val failed = derived.update(style, mapOf(PanelMetric.BatteryLevel to MetricSample.unavailable("gone", Brief.NoSensor)))[sensor.id]!!
        assertEquals(SampleState.Unavailable, failed.state)
        assertEquals(Brief.NoSensor, failed.brief)
        val off = derived.update(style.copy(disabledMetrics = setOf(PanelMetric.BatteryLevel)),
            mapOf(PanelMetric.BatteryLevel to MetricSample.number(1.0, 0)))[sensor.id]!!
        assertEquals(Brief.Disabled, off.brief)
        val text = derived.update(style, mapOf(PanelMetric.BatteryLevel to MetricSample.label("none", 0)))[sensor.id]!!
        assertEquals(Brief.NoMatch, text.brief)
    }
}
