package ds.cooltool.metrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class CustomLibraryTest {
    @Test fun batchImportKeepsExistingPlacementAndAppendsHiddenIdsInLibraryOrder() {
        val added = List(100) { sensor.copy(id = PanelMetric.newCustom(), title = "Added $it") }
        val updated = sensor.copy(title = "Renamed")
        val library = CustomLibrary(added + updated)
        val result = placed.withCustomLibrary(library)
        val style = result.appearance
        assertEquals(placed.appearance.order + added.map { it.id }, style.order)
        assertEquals(library.sensors, style.registry.customSensors)
        assertEquals(updated, style.registry.customSensor(sensor.id))
        assertEquals(placed.appearance.visibleMetrics, style.visibleMetrics)
        assertEquals(placed.appearance.gauges, style.gauges)
        assertEquals(placed.appearance.ranges, style.ranges)
        assertEquals(placed.sampling, result.sampling)
        assertEquals(null, style.registry.customSensor(PanelMetric.BatteryLevel))
        assertEquals(null, style.registry.customSensor(PanelMetric.newCustom()))
    }

    private val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
        recipe = CustomRecipe(pattern = "(.*)"))
    private val placed = ProfileContent().saveCustomSensor(sensor, true, true, false, PlotRange(0.0, 1.0), null)
    private val unplaced = placed.copy(appearance = placed.appearance.copy(visibleMetrics = setOf(PanelMetric.BatteryLevel),
        gauges = emptySet()))
    private val collection = ProfileCollection("one", listOf(
        PanelProfile("one", "One", content = placed),
        PanelProfile("two", "Two", content = unplaced.copy(appearance = unplaced.appearance.copy(
            palette = PanelPalette(sensors = mapOf(sensor.id to SensorPalette(text = 0xFF445566L)))))),
    ))

    private fun ProfileCollection.content(id: String) = profiles.single { it.id == id }.content
    private fun ProfileCollection.change(id: String, edit: (ProfileContent) -> ProfileContent) =
        copy(profiles = profiles.map { if (it.id == id) it.copy(content = edit(it.content)) else it })

    private fun ProfileCollection.template(id: String, text: String?) = change(id) {
        it.copy(appearance = it.appearance.copy(readingTemplates =
            if (text == null) it.appearance.readingTemplates - sensor.id
            else it.appearance.readingTemplates + (sensor.id to text)))
    }

    @Test fun templatesStayInTheirProfileThroughSwitchingResetAndSharedDefinitionEdits() {
        val first = collection.template("one", "{icon}{value} suffix").withSharedLibrary(collection)
        assertEquals(collection.profiles.last(), first.profiles.last())
        val switched = first.copy(activeId = "two")
        val second = switched.template("two", "prefix {value}").withSharedLibrary(switched)
        assertEquals("{icon}{value} suffix", second.content("one").appearance.readingTemplates[sensor.id])
        assertEquals("prefix {value}", second.active.content.appearance.readingTemplates[sensor.id])
        val renamed = second.change("two") {
            it.copy(appearance = it.appearance.withCustomDefinition(sensor.copy(title = "Renamed"), PlotRange(-5.0, 5.0)))
        }.withSharedLibrary(second)
        assertEquals("{icon}{value} suffix", renamed.content("one").appearance.readingTemplates[sensor.id])
        val reset = renamed.template("two", null).withSharedLibrary(renamed)
        assertFalse(sensor.id in reset.content("two").appearance.readingTemplates)
        assertEquals("{icon}{value} suffix", reset.copy(activeId = "one").active.content.appearance.readingTemplates[sensor.id])
    }

    @Test fun localExportAndBackupPreserveIndependentTemplates() {
        val configured = collection.template("one", "{icon}{value} suffix").template("two", "prefix {value}")
        val local = ProfileCodec.encodeCollection(configured)
        val root = Json.parseToJsonElement(local).jsonObject
        assertFalse("readingTemplate" in root.getValue("customSensors").jsonArray.single().jsonObject)
        assertEquals(configured, ProfileCodec.decodeCollection(local))
        configured.profiles.forEach { profile ->
            assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
        }
        val restored = ProfileCodec.decodeBackup(ProfileCodec.exportBackup(configured, AppSettings())).collection()
        assertEquals(configured.profiles.map { it.content }, restored.profiles.map { it.content })
    }

    @Test fun newProfilesUseDefaultAndImportsKeepTheirOwnTemplateForKnownSensors() {
        val configured = collection.template("one", "Local {value}")
        val duplicate = configured.add("Copy", configured.content("one")).withSharedLibrary(configured)
        assertEquals("Local {value}", duplicate.profiles.last().content.appearance.readingTemplates[sensor.id])
        val blank = configured.copy(profiles = configured.profiles + PanelProfile("blank", "Blank"))
            .withSharedLibrary(configured)
        assertFalse(sensor.id in blank.content("blank").appearance.readingTemplates)
        val incoming = placed.copy(appearance = placed.appearance.copy(readingTemplates = mapOf(sensor.id to "Imported {value}")))
        val imported = configured.copy(profiles = configured.profiles + PanelProfile("import", "Import", content = incoming))
            .withSharedLibrary(configured)
        assertEquals("Imported {value}", imported.content("import").appearance.readingTemplates[sensor.id])
        assertEquals("Local {value}", imported.content("one").appearance.readingTemplates[sensor.id])
        val deleted = imported.change("one") { it.deleteCustomSensor(sensor.id) }.withSharedLibrary(imported)
        assertTrue(deleted.profiles.all { sensor.id !in it.content.appearance.readingTemplates })
    }

    @Test fun importingANewSensorDoesNotCopyItsTemplateToOtherProfiles() {
        val newcomer = CustomSensor(title = "New", shortLabel = "N", unit = MetricUnit.Scalar)
        val incoming = placed.addCustomSensor(newcomer).let {
            it.copy(appearance = it.appearance.copy(readingTemplates = mapOf(newcomer.id to "New {value}")))
        }
        val imported = collection.copy(profiles = collection.profiles + PanelProfile("import", "Import", content = incoming))
            .withSharedLibrary(collection)
        assertEquals("New {value}", imported.content("import").appearance.readingTemplates[newcomer.id])
        assertTrue(imported.profiles.take(2).all { newcomer.id !in it.content.appearance.readingTemplates })
        assertTrue(imported.profiles.all { newcomer.id in it.content.appearance.registry })
    }

    @Test fun templatesInTheSharedLibraryAreRejected() {
        val root = Json.parseToJsonElement(ProfileCodec.export(collection.profiles.first())).jsonObject
        val oldLibrary = JsonArray(listOf(JsonObject(root.getValue("customSensors").jsonArray.single().jsonObject +
            ("readingTemplate" to JsonPrimitive("Old {value}")))))
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decode(JsonObject(root + ("customSensors" to oldLibrary)).toString())
        }
    }

    @Test fun allCustomPresentationStaysLocalIncludingAcrossDefinitionUpdates() {
        val before = collection
        val changed = before.change("one") { it.copy(appearance = it.appearance.copy(
            sensorIcons = mapOf(sensor.id to "battery"), shortLabels = mapOf(sensor.id to "Lcl"),
            displayUnits = mapOf(sensor.id to DisplayUnit.Percent), ranges = mapOf(sensor.id to PlotRange(-10.0, 10.0)),
            alerts = mapOf(sensor.id to SensorAlert(above = 8.0)))) }.withSharedLibrary(before)
        assertEquals(before.profiles.last(), changed.profiles.last())
        assertEquals(changed, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(changed)))
        val renamed = changed.change("two") {
            it.copy(appearance = it.appearance.withCustomDefinition(sensor.copy(title = "Shared rename"), PlotRange(0.0, 2.0)))
        }.withSharedLibrary(changed)
        val first = renamed.content("one").appearance
        assertEquals("Shared rename", first.registry.customSensors.single().title)
        assertEquals(PlotRange(-10.0, 10.0), first.ranges[sensor.id])
        assertEquals("battery", first.sensorIcons[sensor.id])
        assertEquals("Lcl", first.shortLabels[sensor.id])
        assertEquals(DisplayUnit.Percent, first.displayUnits[sensor.id])
        assertEquals(SensorAlert(above = 8.0), first.alerts[sensor.id])
    }

    @Test fun anEditInOneProfileReachesEveryProfileButColorsAndPlacementStay() {
        val edited = collection.change("one") {
            it.copy(appearance = it.appearance.withCustomDefinition(sensor.copy(title = "Renamed"), PlotRange(-5.0, 5.0))
                .copy(alerts = mapOf(sensor.id to SensorAlert(below = -3.0, above = 3.0)),
                    palette = PanelPalette(sensors = mapOf(sensor.id to SensorPalette(text = 0xFF112233L)))))
        }.withSharedLibrary(collection)
        val other = edited.content("two").appearance
        assertEquals("Renamed", other.registry.customSensors.single().title)
        assertEquals(PlotRange(0.0, 1.0), other.ranges[sensor.id])
        assertFalse(sensor.id in other.alerts)
        assertEquals(0xFF445566L, other.staticArgb(sensor.id))
        assertFalse(sensor.id in other.visibleMetrics)
        assertEquals(collection.profiles.last().revision + 1, edited.profiles.last().revision)
        assertEquals(edited.content("one").appearance.customLibrary(), other.customLibrary())
    }

    @Test fun aNewBlankProfileNeverRemovesSensorsAndShowsNoneOfThem() {
        val added = collection.copy(profiles = collection.profiles + PanelProfile("three", "Three"))
            .withSharedLibrary(collection)
        assertEquals(collection.profiles, added.profiles.take(2))
        val blank = added.content("three").appearance
        assertEquals(listOf(sensor), blank.registry.customSensors)
        assertFalse(sensor.id in blank.ranges)
        assertFalse(sensor.id in blank.requestedMetrics)
    }

    @Test fun anImportedProfileKeepsLocalVersionsAndAddsNewSensorsEverywhere() {
        val newcomer = CustomSensor(title = "New", shortLabel = "N", unit = MetricUnit.Scalar)
        val incoming = placed.copy(appearance = placed.appearance.withCustomDefinition(sensor.copy(title = "Theirs"), PlotRange(7.0, 9.0)))
            .addCustomSensor(newcomer)
        val imported = collection.copy(profiles = collection.profiles + PanelProfile("three", "Three", content = incoming))
            .withSharedLibrary(collection)
        imported.profiles.forEach { profile ->
            val style = profile.content.appearance
            assertEquals(listOf(sensor.id, newcomer.id), style.registry.customSensors.map { it.id })
            assertEquals("Fixture", style.registry.customSensors.first().title)
            assertEquals(if (profile.id == "three") PlotRange(7.0, 9.0) else PlotRange(0.0, 1.0), style.ranges[sensor.id])
            assertFalse(newcomer.id in style.requestedMetrics)
        }
        // A sensor already here keeps its placement in the imported profile.
        assertTrue(sensor.id in imported.content("three").appearance.visibleMetrics)
    }

    @Test fun deletingInOneProfileCleansEveryProfile() {
        val deleted = collection.change("two") { it.deleteCustomSensor(sensor.id) }.withSharedLibrary(collection)
        deleted.profiles.forEach { profile ->
            val style = profile.content.appearance
            assertTrue(style.registry.customSensors.isEmpty())
            assertFalse(sensor.id in style.requestedMetrics)
            assertFalse(sensor.id in style.order)
            assertFalse(sensor.id in style.ranges || sensor.id in style.palette.sensors)
        }
    }

    @Test fun documentsWriteTheLibraryOnceAndRoundTrip() {
        val shared = collection.withSharedLibrary(collection)
        assertEquals(collection, shared)
        val local = ProfileCodec.encodeCollection(collection)
        val root = Json.parseToJsonElement(local).jsonObject
        assertEquals(ProfileCodec.CurrentVersion, root.getValue("schemaVersion").jsonPrimitive.content.toInt())
        assertEquals(1, root.getValue("customSensors").jsonArray.size)
        assertFalse("range" in root.getValue("customSensors").jsonArray.single().jsonObject)
        assertEquals(collection, ProfileCodec.decodeCollection(local))
        val exported = ProfileCodec.export(collection.profiles.last())
        assertEquals(1, Json.parseToJsonElement(exported).jsonObject.getValue("customSensors").jsonArray.size)
        val decoded = ProfileCodec.decode(exported).content
        assertEquals(collection.profiles.last().content, decoded)
    }
}
