package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SensorRegistryTest {
    private fun sensor(title: String = "OEM reading", unit: MetricUnit = MetricUnit.Milliamps) =
        CustomSensor(title = title, shortLabel = "X", unit = unit)

    private fun configured(sensor: CustomSensor): ProfileContent {
        val content = ProfileContent().addCustomSensor(sensor)
        return content.copy(
            appearance = content.appearance.copy(
                visibleMetrics = setOf(sensor.id), gauges = setOf(sensor.id), charts = listOf(ChartLane(ChartSource.History(sensor.id))),
                ranges = mapOf(sensor.id to PlotRange(-100.0, 100.0)),
                palette = PanelPalette(sensors = mapOf(sensor.id to SensorPalette(0xFF123456L, 0xFF654321L))),
                readingTemplates = mapOf(sensor.id to "OEM: {value}"),
            ),
            sampling = content.sampling.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(7_000))),
        )
    }

    @Test fun identityIsOpaqueStableNamespacedAndIndependentOfMetadata() {
        val first = sensor()
        val second = sensor()
        assertNotEquals(first.id, second.id)
        assertEquals(first.id, PanelMetric.fromStorageKey(first.id.storageKey))
        assertEquals(first.id, first.copy(title = "Renamed").id)
        assertEquals(PanelMetric.BatteryLevel, PanelMetric.fromStorageKey("battery"))
        assertFalse(PanelMetric.entries.any { it.isCustom })
        listOf("OEM reading", "custom_battery", "custom_" + "A".repeat(32), "../battery").forEach {
            assertThrows(IllegalArgumentException::class.java) { PanelMetric.fromStorageKey(it) }
        }
        assertThrows(IllegalArgumentException::class.java) { first.copy(id = PanelMetric.BatteryLevel) }
    }

    @Test fun readingKeysBelongToOneRegistryAndTrackSourceChanges() {
        val a = sensor()
        val b = sensor()
        val old = SensorRegistry(listOf(a, b))
        val updated = b.copy(unit = MetricUnit.Text)
        val current = SensorRegistry(listOf(updated))
        assertNull(old.readIdentity(PanelMetric.BatteryLevel))
        assertNull(current.readIdentity(a.id))
        assertEquals(a.readIdentity(), old.readIdentity(a.id))
        assertEquals(b.readIdentity(), old.readIdentity(b.id))
        assertEquals(updated.readIdentity(), current.readIdentity(b.id))
        assertNotEquals(old.readIdentity(b.id), current.readIdentity(b.id))
    }

    @Test fun registryIsProfileLocalIndexedAndRejectsDuplicatesAndBadMetadata() {
        val first = sensor()
        val registry = SensorRegistry(listOf(first))
        assertEquals(first.title, registry[first.id].title)
        assertFalse(first.id in SensorRegistry.BuiltIn)
        assertThrows(IllegalArgumentException::class.java) { SensorRegistry(listOf(first, first)) }
        assertThrows(IllegalArgumentException::class.java) { first.copy(title = "\n") }
        assertThrows(IllegalArgumentException::class.java) { first.copy(shortLabel = "long") }
        assertThrows(IllegalArgumentException::class.java) { first.copy(unit = MetricUnit.Clock) }
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(visibleMetrics = setOf(first.id))
        }
    }

    @Test fun referencesCadencesAndTextVersusNumberUseTheRegistry() {
        val number = sensor()
        val text = sensor("Status", MetricUnit.Text)
        val registry = SensorRegistry(listOf(number, text))
        val appearance = PanelAppearance(registry = registry, visibleMetrics = setOf(number.id),
            gauges = setOf(number.id), ranges = mapOf(number.id to PlotRange(-1.0, 1.0)))
        assertEquals(setOf(number.id), appearance.requestedMetrics)
        assertEquals(mapOf(number.id to 2_000L), appearance.samplingIntervals(SamplingSettings()))
        assertTrue(supportsPlot(number.id, registry))
        assertFalse(supportsPlot(text.id, registry))
        assertNull(plotRange(number.id, emptyMap(), appearance.copy(ranges = emptyMap())))
        assertThrows(IllegalArgumentException::class.java) { appearance.copy(gauges = setOf(text.id)) }
    }

    @Test fun localCollectionHasNoFixedCountAndRoundTripsAllReferences() {
        val custom = sensor()
        val original = configured(custom)
        val profile = PanelProfile("first", "Everyday", content = original)
        val collection = ProfileCollection("first", listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val sensors = List(1_500) { sensor("Reading $it") }
        val large = profile.copy(content = ProfileContent(appearance = PanelAppearance(registry = SensorRegistry(sensors))))
        val many = ProfileCollection("first", listOf(large))
        val document = ProfileCodec.encodeCollection(many)
        assertTrue(document.toByteArray().size > ProfileCodec.MaxBytes)
        assertEquals(many, ProfileCodec.decodeCollection(document))
        assertThrows(ProfileDocumentException::class.java) { ProfileCodec.decode(ProfileCodec.export(large)) }
    }

    @Test fun portableMetadataRoundTripsAndRemappingPreservesEveryReference() {
        val custom = sensor()
        val original = configured(custom)
        val duplicate = original.withFreshCustomIds()
        val id = duplicate.appearance.registry.customSensors.single().id
        assertNotEquals(custom.id, id)
        assertEquals(setOf(id), duplicate.appearance.visibleMetrics)
        assertEquals(setOf(id), duplicate.appearance.gauges)
        assertEquals(id, duplicate.appearance.historyMetrics.firstOrNull())
        assertEquals(original.appearance.ranges[custom.id], duplicate.appearance.ranges[id])
        assertEquals(original.appearance.palette.sensors[custom.id], duplicate.appearance.palette.sensors[id])
        assertEquals(original.appearance.readingTemplates[custom.id], duplicate.appearance.readingTemplates[id])
        assertEquals(original.sampling.overrides[custom.id], duplicate.sampling.overrides[id])
        assertEquals(original.appearance.order.indexOf(custom.id), duplicate.appearance.order.indexOf(id))
        assertTrue(custom.id in original.appearance.registry)
        val imported = ProfileCodec.decode(ProfileCodec.export(PanelProfile("one", "One", content = original))).content
        assertEquals(listOf(custom), imported.appearance.registry.customSensors)
        assertEquals(original.appearance, imported.appearance)
    }

    @Test fun deletionCleansEveryReferenceAndKeepsThePanelUsable() {
        val custom = sensor()
        val original = configured(custom)
        val deleted = original.deleteCustomSensor(custom.id)
        assertTrue(deleted.appearance.registry.customSensors.isEmpty())
        assertEquals(PanelAppearance().order, deleted.appearance.order)
        assertEquals(setOf(PanelMetric.BatteryLevel), deleted.appearance.visibleMetrics)
        assertTrue(deleted.appearance.gauges.isEmpty())
        assertNull(deleted.appearance.historyMetrics.firstOrNull())
        assertTrue(deleted.appearance.ranges.isEmpty())
        assertTrue(deleted.appearance.palette.sensors.isEmpty())
        assertTrue(deleted.appearance.readingTemplates.isEmpty())
        assertTrue(deleted.sampling.overrides.isEmpty())
        assertEquals(setOf(custom.id), original.appearance.visibleMetrics)
    }

    @Test fun malformedCustomMetadataIsRejected() {
        val old = PanelProfile("one", "Everyday", content = ProfileContent(PanelAppearance(widthDp = 280)))
        assertEquals(old.content, ProfileCodec.decode(ProfileCodec.export(old)).content)
        val custom = sensor()
        val document = ProfileCodec.export(old.copy(content = configured(custom).let {
            it.copy(appearance = it.appearance.copy(readingTemplates = emptyMap(), widthDp = 280))
        }))
        val root = Json.parseToJsonElement(document).jsonObject
        val definitions = root.getValue("customSensors").jsonArray
        fun changed(entries: List<JsonElement>): String =
            JsonObject(root + ("customSensors" to JsonArray(entries))).toString()
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.decode(changed(definitions + definitions.first())) }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decode(changed(listOf(JsonObject(definitions.first().jsonObject + ("source" to JsonPrimitive("/proc/stat"))))))
        }
    }

    @Test fun hundredsOfPortableDefinitionsAreNotLimitedByTheOldRowCap() {
        val registry = SensorRegistry(List(180) { sensor("Reading $it") })
        val content = ProfileContent(appearance = PanelAppearance(registry = registry))
        val document = ProfileCodec.export(PanelProfile("many", "Many", content = content))
        assertEquals(content, ProfileCodec.decode(document).content)
    }
}
