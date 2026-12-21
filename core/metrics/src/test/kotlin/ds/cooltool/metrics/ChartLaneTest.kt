package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ChartLaneTest {
    private val cpu = PanelMetric.CpuSystem
    private val battery = PanelMetric.BatteryCurrent

    /** A schema 39 document of [appearance] with its one chart as schema 39 stored it. */
    private fun schema39(appearance: PanelAppearance, chart: PanelMetric?, equalizer: Boolean, color: Long?): String {
        val profile = PanelProfile("one", "One", 2, ProfileContent(appearance))
        val root = Json.parseToJsonElement(ProfileCodec.encodeCollection(ProfileCollection("one", listOf(profile)))).jsonObject
        val profiles = root.getValue("profiles").jsonArray.map { element ->
            val stored = element.jsonObject
            val visual = stored.getValue("appearance").jsonObject
            val palette = (visual["palette"]?.jsonObject ?: JsonObject(mapOf("sensors" to JsonObject(emptyMap())))) +
                (color?.let { mapOf("chart" to JsonPrimitive(it)) } ?: emptyMap())
            val old = visual - "charts" - "chartGapDp" + mapOf("chart" to (chart?.storageKey?.let(::JsonPrimitive) ?: JsonNull),
                "equalizer" to JsonPrimitive(equalizer), "palette" to JsonObject(palette))
            JsonObject(stored + ("appearance" to JsonObject(old)))
        }
        return JsonObject(root + mapOf("schemaVersion" to JsonPrimitive(39), "profiles" to JsonArray(profiles))).toString()
    }

    private fun upgraded(text: String) = ProfileCodec.decodeCollection(text).profiles.single().content.appearance

    @Test fun schema39ChartBecomesOneLaneKeepingItsColorAlphaAsOpacity() {
        val base = PanelAppearance(visibleMetrics = setOf(cpu))
        val history = upgraded(schema39(base, cpu, equalizer = false, color = 0x66123456L))
        assertEquals(listOf(ChartLane(ChartSource.History(cpu))), history.charts)
        assertEquals(40, history.chartOpacity(ChartSource.History(cpu)))
        assertEquals(0f, history.chartGapDp)
        // The equalizer won over a remembered sensor; that sensor is not kept.
        val equalizer = upgraded(schema39(base, cpu, equalizer = true, color = null))
        assertEquals(listOf(ChartLane(ChartSource.Equalizer)), equalizer.charts)
        assertTrue(upgraded(schema39(base, null, equalizer = false, color = 0x66123456L)).charts.isEmpty())
    }

    @Test fun lanesRoundTripWithOpacityWeightsAndGap() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.History(cpu), 250),
            ChartLane(ChartSource.Equalizer), ChartLane(ChartSource.History(battery), weight = 50)), chartGapDp = 3.5f,
            chartOpacityPercent = 35, chartSettings = mapOf(ChartSource.Equalizer to ChartSettings(opacityPercent = 0)))
        val profile = PanelProfile("lanes", "Lanes", content = ProfileContent(style))
        assertEquals(style, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }

    @Test fun lanesAreLimitedUniqueAndOnlyForPlottableSensors() {
        val lanes = listOf(cpu, battery, PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable).map { ChartLane(ChartSource.History(it)) }
        assertEquals(5, PanelAppearance(charts = lanes + ChartLane(ChartSource.Equalizer)).charts.size)
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(charts = lanes + ChartLane(ChartSource.Equalizer) +
            ChartLane(ChartSource.History(PanelMetric.NetworkRx))) }
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(charts = listOf(ChartLane(ChartSource.Equalizer), ChartLane(ChartSource.Equalizer)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(charts = listOf(ChartLane(ChartSource.History(PanelMetric.NetworkTransport))))
        }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(chartGapDp = 32.5f) }
        assertThrows(IllegalArgumentException::class.java) { ChartLane(ChartSource.Equalizer, weight = 0) }
    }

    @Test fun lanesSwitchTheirSensorsOnAndOffLikeCards() {
        val style = PanelAppearance(visibleMetrics = emptySet()).withSensorEnabled(cpu, false)
        val added = style.withChartAdded(ChartSource.History(cpu)).withChartAdded(ChartSource.Equalizer)
        assertFalse(cpu in added.disabledMetrics)
        assertEquals(listOf(cpu), added.historyMetrics)
        val moved = added.withChartMoved(1, 0)
        assertEquals(listOf(ChartSource.Equalizer, ChartSource.History(cpu)), moved.charts.map { it.source })
        val swapped = moved.withChartSource(1, ChartSource.History(battery))
        assertTrue(cpu in swapped.disabledMetrics)
        assertEquals(listOf(battery), swapped.historyMetrics)
        assertFalse(swapped.chartSourceFree(ChartSource.Equalizer, 1))
        assertTrue(swapped.chartSourceFree(ChartSource.Equalizer, 0))
    }

    @Test fun newLanesAreAverageWidthAndColorsFollowTheSensorUntilSet() {
        val style = PanelAppearance(charts = listOf(ChartLane(ChartSource.History(cpu), weight = 300),
            ChartLane(ChartSource.Equalizer, weight = 100)))
        assertEquals(200, style.withChartAdded(ChartSource.History(battery)).charts.last().weight)
        assertTrue(style.withEqualChartWeights().chartWeightsEqual)
        val lane = ChartSource.History(cpu)
        val own = style.withSensorColor(cpu, SensorColorChannel.Color, 0x2000FF00L)
        // The sensor's color at the global opacity; its own alpha is not used.
        assertEquals(0x9900FF00L, own.chartArgb(lane))
        assertEquals(0x0000FF00L, own.copy(chartOpacityPercent = 0).chartArgb(lane))
        assertEquals(0xFF00FF00L, own.withChartSettings(lane, ChartSettings(opacityPercent = 100)).chartArgb(lane))
    }

    @Test fun lanesOfDeletedCustomSensorsAreRemoved() {
        val sensor = CustomSensor(PanelMetric.newCustom(), "Custom", "C", MetricUnit.Percent)
        val style = PanelAppearance(registry = SensorRegistry(listOf(sensor)), order = PanelMetric.entries + sensor.id,
            charts = listOf(ChartLane(ChartSource.History(sensor.id)), ChartLane(ChartSource.Equalizer)))
        assertEquals(listOf(ChartLane(ChartSource.Equalizer)), style.withoutCustomSensor(sensor.id).charts)
    }
}
