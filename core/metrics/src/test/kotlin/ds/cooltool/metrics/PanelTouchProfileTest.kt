package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class PanelTouchProfileTest {
    @Test fun profilesPassTouchesThroughByDefault() {
        assertTrue(PanelAppearance().bypassTouches)
        val document = ProfileCodec.export(PanelProfile("old", "Old"))
        assertTrue(ProfileCodec.decode(document).content.appearance.bypassTouches)
    }

    @Test fun touchChoiceAndFullOpacityRangeSurviveLocalAndPortableProfiles() {
        listOf(true, false).forEach { bypass ->
            listOf(0, 50, 80, 100).forEach { opacity ->
                val profile = PanelProfile("panel", "Panel", content = ProfileContent(
                    PanelAppearance(bypassTouches = bypass, opacityPercent = opacity)))
                val collection = ProfileCollection(profile.id, listOf(profile))
                assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
                assertEquals(profile.content, ProfileCodec.decode(ProfileCodec.export(profile)).content)
            }
        }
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
