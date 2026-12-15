package ds.cooltool.metrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class LabelSpacesTest {
    private val a = PanelMetric.BatteryLevel
    private val b = PanelMetric.MemoryAvailable
    private val c = PanelMetric.CpuSystem
    private val grid = PanelAppearance(visibleMetrics = setOf(a, b, c), labelRows = listOf(listOf(a, b), listOf(c)))

    @Test fun spacesWidenTheirCardAndShiftFollowingColumns() {
        val spaced = grid.withLabelSpaces(a, 2)
        assertEquals(3, spaced.labelCells(a))
        assertEquals(listOf(0, 3), spaced.labelColumnStarts(listOf(a, b)))
        assertEquals(4, spaced.labelColumnCount)
        // Columns sit side by side: text spacing is vertical only.
        assertEquals(80 * 3, spaced.labelSpanWidthDp(0, 3))
        assertEquals(grid.labelRows, spaced.labelRows)
        assertEquals(grid, spaced.withLabelSpaces(a, 0))
    }

    @Test fun spacesTravelWithTheirCardButAreRemovedWhenTheCardIsRemoved() {
        val spaced = grid.withLabelSpaces(a, 1)
        val moved = spaced.moveCard(a, false, 1, 1)
        assertEquals(listOf(listOf(b), listOf(c, a)), moved.rows(false))
        assertEquals(2, moved.labelCells(a))
        val hidden = spaced.withVisibility(a, false)
        assertFalse(a in hidden.labelSpaces)
        assertEquals(1, hidden.withVisibility(a, true).labelCells(a))
        assertEquals(spaced, spaced.withVisibility(a, true))
        assertThrows(IllegalArgumentException::class.java) { grid.withLabelSpaces(a, MaxLabelSpaces + 1) }
        assertThrows(IllegalArgumentException::class.java) { grid.copy(labelSpaces = mapOf(a to 0)) }
    }

    @Test fun addingFromTheChooserClearsDormantSpacesAndPreservesOtherCards() {
        val dormant = grid.withLabelSpaces(b, 2).copy(
            visibleMetrics = grid.visibleMetrics - a,
            labelSpaces = mapOf(a to 3, b to 2),
        )
        val added = dormant.withVisibility(a, true)
        assertEquals(1, added.labelCells(a))
        assertEquals(3, added.labelCells(b))
    }

    @Test fun spacesAndNarrowColumnsRoundTripInSchema27() {
        val style = grid.withLabelSpaces(b, 2).withLabelColumnWidth(0, 32)
        val profile = PanelProfile("spaces", "Spaces", content = ProfileContent(style))
        val document = ProfileCodec.export(profile)
        assertEquals(style, ProfileCodec.decode(document).content.appearance)
        val collection = ProfileCollection(profile.id, listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
    }

}
