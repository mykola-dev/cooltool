package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class GaugeOrientationProfileTest {
    @Test fun schema29RoundTripsOrientationLengthAndAllPlacements() {
        listOf(
            PanelAppearance(gaugeOrientation = GaugeOrientation.Horizontal),
            PanelAppearance(gaugeLengthDp = 8),
            PanelAppearance(gaugeLengthDp = 240, gaugeOrientation = GaugeOrientation.Horizontal),
            PanelAppearance(gaugePlacement = GaugePlacement.Right),
            PanelAppearance(gaugePlacement = GaugePlacement.Bottom),
        ).forEach { appearance ->
            val profile = PanelProfile("gauges", "Gauges", content = ProfileContent(appearance))
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
            val document = ProfileCodec.export(profile)
            assertEquals(profile.content, ProfileCodec.decode(document).content)
        }
    }

    @Test fun lengthOutsideTheRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(gaugeLengthDp = 7) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(gaugeLengthDp = 241) }
    }
}
