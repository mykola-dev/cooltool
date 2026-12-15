package ds.cooltool.metrics

import ds.cooltool.access.Access
import org.junit.Assert.*
import org.junit.Test

class DerivedSourceTest {
    private val recipe = CustomRecipe(CustomSourceKind.Derived, pattern = "([0-9.]+)", formula = "x*2", source = PanelMetric.BatteryLevel)
    private val sensor = CustomSensor(title = "Double battery", shortLabel = "DB", unit = MetricUnit.Scalar, recipe = recipe)

    @Test fun readingsBecomePlainText() {
        assertEquals("42.5", MetricSample.number(42.5, 0).derivedInput())
        assertEquals("1200000", MetricSample.number(1.2e6, 0).derivedInput())
        assertEquals("0.0001", MetricSample.number(1e-4, 0).derivedInput())
        assertEquals("Charging", MetricSample.label("Charging", 0).derivedInput())
        assertEquals("14:05", MetricSample(SampleState.Ready, MetricValue.Clock(0, "14:05", "HH:mm")).derivedInput())
        assertEquals("3/9", MetricSample(SampleState.Stale, MetricValue.Satellites(3, 9)).derivedInput())
        assertNull(MetricSample.unavailable("x", Brief.Failed).derivedInput())
    }

    @Test fun aDerivedRecipeNamesOneBuiltInSensorAndHasNoBinding() {
        assertThrows(IllegalArgumentException::class.java) { CustomRecipe(CustomSourceKind.Derived, pattern = "(.+)") }
        assertThrows(IllegalArgumentException::class.java) {
            CustomRecipe(CustomSourceKind.Attribute, pattern = "(.+)", source = PanelMetric.BatteryLevel)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CustomRecipe(CustomSourceKind.Derived, pattern = "(.+)", source = PanelMetric.newCustom())
        }
        assertThrows(IllegalArgumentException::class.java) { CustomBinding(CustomSourceKind.Derived, "battery") }
    }

    @Test fun derivedSensorsRoundTripAtSchema30AndKeepTheirSourceOnImport() {
        val profile = PanelProfile("derived", "Derived", content = ProfileContent(PanelAppearance(
            registry = SensorRegistry(listOf(sensor)), visibleMetrics = setOf(sensor.id))))
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val document = ProfileCodec.export(profile)
        val imported = ProfileCodec.decode(document).content.appearance.registry.customSensors.single()
        assertEquals(PanelMetric.BatteryLevel, imported.derivedSource)
    }

    @Test fun aDerivedSensorNeedsWhatItsSourceNeeds() {
        val gnss = sensor.copy(recipe = recipe.copy(source = PanelMetric.GnssSatellites))
        assertEquals(setOf(Access.PreciseLocation),
            accessRequirements(gnss.id, SamplingSettings(), SensorRegistry(listOf(gnss))))
        assertEquals(emptySet<Access>(), accessRequirements(sensor.id, SamplingSettings(), SensorRegistry(listOf(sensor))))
    }
}
