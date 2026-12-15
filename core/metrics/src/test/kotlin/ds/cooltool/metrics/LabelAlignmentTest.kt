package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class LabelAlignmentTest {
    private val style = PanelAppearance(
        labelHorizontalAlignment = LabelHorizontalAlignment.Right,
        labelVerticalAlignment = LabelVerticalAlignment.Bottom,
        labelHorizontalPaddingDp = 7, labelVerticalPaddingDp = 4,
    )

    @Test fun defaultsPreserveExistingAppearance() {
        val default = PanelAppearance()
        assertEquals(LabelHorizontalAlignment.Left, default.labelHorizontalAlignment)
        assertEquals(LabelVerticalAlignment.Top, default.labelVerticalAlignment)
        assertEquals(0, default.labelHorizontalPaddingDp)
        assertEquals(0, default.labelVerticalPaddingDp)
        val old = default.copy(widthDp = 280)
        val profile = PanelProfile("old", "Old", content = ProfileContent(old))
        val document = ProfileCodec.export(profile)
        assertEquals(old, ProfileCodec.decode(document).content.appearance)
    }

    @Test fun allNineAlignmentPairsAndPaddingSurviveLocalAndPortableRoundTrips() {
        LabelHorizontalAlignment.entries.forEach { horizontal ->
            LabelVerticalAlignment.entries.forEach { vertical ->
                val appearance = style.copy(labelHorizontalAlignment = horizontal, labelVerticalAlignment = vertical)
                val profile = PanelProfile("fixture", "Fixture", content = ProfileContent(appearance = appearance))
                val collection = ProfileCollection(profile.id, listOf(profile))
                assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
                assertEquals(appearance, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
            }
        }
    }

    @Test fun duplicatesAndSwitchingKeepProfileLocalSettingsAndSampling() {
        val everyday = PanelProfile("everyday", "Everyday")
        val styled = everyday.content.copy(appearance = style)
        val profiles = ProfileCollection(everyday.id, listOf(everyday))
            .add("Aligned", styled, "aligned").select("aligned")
            .add("Copy", styled.withFreshCustomIds(), "copy")
        assertEquals(style, profiles.select("copy").active.content.appearance)
        assertEquals(everyday.content, profiles.select("everyday").active.content)
        val moved = style.withLabelColumnWidth(0, 140)
        assertEquals(style.labelHorizontalAlignment, moved.labelHorizontalAlignment)
        assertEquals(style.labelVerticalPaddingDp, moved.labelVerticalPaddingDp)
        assertEquals(style.requestedMetrics, moved.requestedMetrics)
        assertEquals(style.samplingIntervals(SamplingSettings()), moved.samplingIntervals(SamplingSettings()))
    }

    @Test fun invalidPaddingUnknownAlignmentsAndSchemaDowngradesAreRejected() {
        listOf(-1, 25).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { style.copy(labelHorizontalPaddingDp = invalid) }
            assertThrows(IllegalArgumentException::class.java) { style.copy(labelVerticalPaddingDp = invalid) }
        }
        val document = ProfileCodec.export(PanelProfile("fixture", "Fixture", content = ProfileContent(appearance = style)))
        listOf(
            document.replace("\"Right\"", "\"Justified\""),
            document.replace("\"Bottom\"", "\"Unknown\""),
            document.replace("\"labelHorizontalPaddingDp\": 7", "\"labelHorizontalPaddingDp\": \"7\""),
            document.replace("\"labelVerticalPaddingDp\": 4", "\"labelVerticalPaddingDp\": 999999999999"),
        ).forEach { invalid ->
            assertThrows(RuntimeException::class.java) { ProfileCodec.decode(invalid) }
        }
    }

    @Test fun productionPlacementUsesOnlyPositiveFreeSpaceAndIndependentAxes() {
        assertEquals(listOf(0, 30, 60), LabelHorizontalAlignment.entries.map { labelHorizontalOffset(it, 100, 40) })
        assertEquals(listOf(0, 35, 70), LabelVerticalAlignment.entries.map { labelVerticalOffset(it, 90, 20) })
        assertEquals(30, labelHorizontalOffset(LabelHorizontalAlignment.Center, 101, 40))
        LabelHorizontalAlignment.entries.forEach {
            assertEquals(0, labelHorizontalOffset(it, 40, 100))
            assertEquals(0, labelHorizontalOffset(it, 40, 40))
        }
        LabelVerticalAlignment.entries.forEach {
            assertEquals(0, labelVerticalOffset(it, 20, 90))
            assertEquals(0, labelVerticalOffset(it, 0, 0))
        }
        // Padding surrounds the WHOLE block, not each column or row.
        assertEquals(36, labelHorizontalOffset(LabelHorizontalAlignment.Right, 80, 30 + 2 * 7))
        assertEquals(6, labelVerticalOffset(LabelVerticalAlignment.Center, 40 - 2 * 4, 20))
    }

    @Test fun wholeBlockTranslationPreservesEveryInternalLabelCoordinateAndRowBoundary() {
        val fixed = style.withLabelColumnWidth(0, 80)
            .withLabelColumnWidth(1, 140)
        val internal = listOf(0 to 0, 86 to 0, 0 to 20)
        // A 226px wide, 40px tall text block, inside a 400x100 panel text area.
        LabelHorizontalAlignment.entries.forEach { horizontal ->
            LabelVerticalAlignment.entries.forEach { vertical ->
                val placed = fixed.copy(labelHorizontalAlignment = horizontal, labelVerticalAlignment = vertical)
                val x = labelHorizontalOffset(horizontal, 400, 226 + 2 * 7) + 7
                val y = labelVerticalOffset(vertical, 100, 40 + 2 * 4) + 4
                val translated = internal.map { (left, top) -> left + x to top + y }
                assertEquals(internal, translated.map { (left, top) -> left - x to top - y })
                assertEquals(fixed.rows(false), placed.rows(false))
                assertEquals(fixed.labelColumnWidthsDp, placed.labelColumnWidthsDp)
                assertEquals(fixed.samplingIntervals(SamplingSettings()), placed.samplingIntervals(SamplingSettings()))
            }
        }
    }
}
