package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PanelTouchProfileTest {
    @Test fun profilesPassTouchesThroughByDefault() {
        assertTrue(PanelAppearance().bypassTouches)
        val document = ProfileCodec.export(PanelProfile("old", "Old"))
        assertTrue(ProfileCodec.decode(document).content.appearance.bypassTouches)
    }

    @Test fun touchChoiceSurvivesLocalAndPortableProfiles() {
        listOf(true, false).forEach { bypass ->
            val profile = PanelProfile("panel", "Panel", content = ProfileContent(PanelAppearance(bypassTouches = bypass)))
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
            assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
        }
    }

    @Test fun schema42PanelOpacityIsDroppedFromLocalPortableAndBackup() {
        // Older documents showed Audio in percent; the later dBFS upgrade keeps that choice.
        val profile = PanelProfile("one", "One", content = ProfileContent(PanelAppearance(bypassTouches = false,
            displayUnits = mapOf(PanelMetric.Audio to DisplayUnit.Percent)).withInitialSensorColors()))
        val collection = ProfileCollection("one", listOf(profile))
        fun old(text: String): String {
            val root = kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject
            fun row(row: JsonObject) = JsonObject(row + ("appearance" to JsonObject(
                row.getValue("appearance").jsonObject + ("opacityPercent" to JsonPrimitive(37)))))
            return JsonObject(root.toMutableMap().also {
                it["schemaVersion"] = JsonPrimitive(42)
                root["profile"]?.let { p -> it["profile"] = row(p.jsonObject) }
                root["profiles"]?.let { ps -> it["profiles"] = JsonArray(ps.jsonArray.map { p -> row(p.jsonObject) }) }
            }).toString()
        }
        listOf(ProfileCodec.decode(old(ProfileCodec.export(profile))).content.appearance,
            ProfileCodec.decodeCollection(old(ProfileCodec.encodeCollection(collection))).active.content.appearance,
            ProfileCodec.decodeBackup(old(ProfileCodec.exportBackup(collection, AppSettings()))).profiles.single().content.appearance,
        ).forEach { assertEquals(profile.content.appearance, it) }
    }

    @Test fun opaqueModeRequiresNewSchemaAndStaysProfileLocal() {
        val first = PanelProfile("first", "First")
        val opaque = ProfileContent(PanelAppearance(bypassTouches = false))
        val collection = ProfileCollection(first.id, listOf(first))
            .add("Opaque", opaque, "opaque").select("opaque")
            .add("Copy", opaque, "copy")
        val restored = ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection))
        assertFalse(restored.select("copy").active.content.appearance.bypassTouches)
        assertTrue(restored.select("first").active.content.appearance.bypassTouches)
        val document = ProfileCodec.export(restored.select("copy").active)
        assertThrows(IllegalStateException::class.java) {
            ProfileCodec.decode(document.replace("\"bypassTouches\": false", "\"bypassTouches\": 0"))
        }
    }
}
