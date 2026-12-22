package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PresentationMigrationTest {
    private val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(pattern = "(.*)"))
    private val content = ProfileContent().saveCustomSensor(sensor, true, true, false,
        PlotRange(-10.0, 10.0), "Prefix {value}").let {
        it.copy(appearance = it.appearance.copy(sensorIcons = mapOf(sensor.id to "battery"),
            shortLabels = mapOf(sensor.id to "Lcl"), displayUnits = mapOf(sensor.id to DisplayUnit.Percent,
                // Older documents showed Audio in percent.
                PanelMetric.Audio to DisplayUnit.Percent),
            alerts = mapOf(sensor.id to SensorAlert(below = -5.0, above = 5.0)))
            // The upgrade colors unplaced sensors; here every sensor already has its color.
            .withInitialSensorColors())
    }
    private val collection = ProfileCollection("two", listOf(
        PanelProfile("one", "One", 3, content), PanelProfile("two", "Two", 7, content)))
    private val fields = mapOf("range" to "range", "icon" to "icon", "gaugeLabel" to "gaugeLabel",
        "readingTemplate" to "readingTemplate", "unit" to "displayUnit", "alert" to "alert")

    /** Schema 38 and 39 had one chart sensor and an equalizer switch; these fixtures have no lanes. */
    private fun singleChart(appearance: JsonObject): JsonObject {
        assertTrue(appearance.getValue("charts").jsonArray.isEmpty())
        return JsonObject(appearance - "charts" - "chartGapDp" + ("chart" to JsonNull) + ("equalizer" to JsonPrimitive(false)))
    }

    /** Construct the old document shape independently from the migration. */
    private fun legacy(text: String): String {
        val root = Json.parseToJsonElement(text).jsonObject
        val profiles = root["profiles"]?.jsonArray?.map { it.jsonObject } ?: listOf(root.getValue("profile").jsonObject)
        val shared = profiles.first().getValue("metrics").jsonArray.single {
            it.jsonObject.getValue("id").jsonPrimitive.content == sensor.id.storageKey
        }.jsonObject.filterKeys { it in fields }.mapKeys { fields.getValue(it.key) }
        fun strip(profile: JsonObject) = JsonObject(profile + ("metrics" to JsonArray(
            profile.getValue("metrics").jsonArray.map {
                val row = it.jsonObject
                if (row.getValue("id").jsonPrimitive.content == sensor.id.storageKey)
                    JsonObject(row.filterKeys { it !in fields }) else row
            })) + ("appearance" to singleChart(profile.getValue("appearance").jsonObject)))
        return JsonObject(root + mapOf("schemaVersion" to JsonPrimitive(38),
            "customSensors" to JsonArray(root.getValue("customSensors").jsonArray.map { JsonObject(it.jsonObject + shared) })) +
            if ("profiles" in root) mapOf("profiles" to JsonArray(profiles.map(::strip)))
            else mapOf("profile" to strip(profiles.single()))).toString()
    }

    @Test fun localUpgradePreservesAllProfilesIdsRevisionsActiveAndPresentation() {
        val old = legacy(ProfileCodec.encodeCollection(collection))
        val upgraded = ProfileCodec.decodeCollection(old)
        assertEquals(collection, upgraded)
        val encoded = ProfileCodec.encodeCollection(upgraded)
        assertEquals(ProfileCodec.CurrentVersion, Json.parseToJsonElement(encoded).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals(upgraded, ProfileCodec.decodeCollection(encoded))
    }

    @Test fun oldProfileExportsAndBackupsKeepTheirPresentation() {
        assertEquals(content, ProfileCodec.decode(legacy(ProfileCodec.export(collection.profiles.first()))).content)
        val backup = ProfileCodec.decodeBackup(legacy(ProfileCodec.exportBackup(collection, AppSettings(runOnStartup = true))))
        assertEquals(collection.profiles.map { it.content }, backup.profiles.map { it.content })
        assertEquals(1, backup.activeIndex)
        assertTrue(backup.settings.runOnStartup)
    }

    @Test fun interimPerProfileTemplateWinsOverSharedFallback() {
        val old = Json.parseToJsonElement(legacy(ProfileCodec.encodeCollection(collection))).jsonObject
        val profiles = old.getValue("profiles").jsonArray.mapIndexed { index, element ->
            val profile = element.jsonObject
            JsonObject(profile + ("metrics" to JsonArray(profile.getValue("metrics").jsonArray.map {
                val row = it.jsonObject
                if (row.getValue("id").jsonPrimitive.content == sensor.id.storageKey && index == 1)
                    JsonObject(row + ("readingTemplate" to JsonPrimitive("Other {value}"))) else row
            })))
        }
        val migrated = ProfileCodec.decodeCollection(JsonObject(old + ("profiles" to JsonArray(profiles))).toString())
        assertEquals("Prefix {value}", migrated.profiles.first().content.appearance.readingTemplates[sensor.id])
        assertEquals("Other {value}", migrated.profiles.last().content.appearance.readingTemplates[sensor.id])
    }
}
