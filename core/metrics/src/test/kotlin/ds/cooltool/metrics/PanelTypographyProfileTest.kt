package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PanelTypographyProfileTest {
    @Test fun everyFontAndRadiusBoundarySurvivesLocalAndPortableProfiles() {
        PanelFont.entries.forEach { font ->
            listOf(0, 17, 48).forEach { radius ->
                val appearance = PanelAppearance(font = font, cornerRadiusDp = radius.toFloat(),
                    gauges = setOf(PanelMetric.BatteryLevel), charts = listOf(ChartLane(ChartSource.History(PanelMetric.BatteryLevel))))
                val profile = PanelProfile("everyday", "Everyday", content = ProfileContent(appearance))
                val collection = ProfileCollection(profile.id, listOf(profile))
                assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
                assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
            }
        }
    }

    @Test fun rejectsUnknownFontsAndInvalidRadii() {
        val encoded = ProfileCodec.export(PanelProfile("new", "New", content = ProfileContent(
            PanelAppearance(font = PanelFont.Exo2, cornerRadiusDp = 12f))))
        val root = Json.parseToJsonElement(encoded).jsonObject
        fun changed(font: String = "exo_2", radius: Int = 12): String {
            val profile = root.getValue("profile").jsonObject
            val appearance = profile.getValue("appearance").jsonObject
            return JsonObject(root +
                ("profile" to JsonObject(profile + ("appearance" to JsonObject(appearance +
                    ("font" to JsonPrimitive(font)) + ("cornerRadiusDp" to JsonPrimitive(radius))))))).toString()
        }
        assertEquals(PanelFont.Exo2, ProfileCodec.decode(changed()).content.appearance.font)
        listOf(changed(font = "remote_font"), changed(radius = -1), changed(radius = 49))
            .forEach { document ->
                assertThrows(IllegalArgumentException::class.java) { ProfileCodec.decode(document) }
            }
    }

    @Test fun fontAndRadiusStayWithTheirProfileAcrossSwitchDuplicateAndReset() {
        val first = PanelProfile("first", "Everyday")
        val styled = ProfileContent(PanelAppearance(font = PanelFont.JetBrainsMono, cornerRadiusDp = 20f))
        val collection = ProfileCollection(first.id, listOf(first))
            .add("Styled", styled, "styled").select("styled")
            .add("Copy", styled, "copy")
        val reset = collection.edit("styled", 0) { it.copy(appearance = it.appearance.copy(
            font = PanelFont.System, cornerRadiusDp = 0f)) }
        val restored = ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(reset))
        assertEquals(styled, restored.select("copy").active.content)
        assertEquals(first.content, restored.select("first").active.content)
        assertEquals(PanelAppearance(), restored.select("styled").active.content.appearance)
    }
}
