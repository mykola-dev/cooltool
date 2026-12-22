package ds.cooltool

import ds.cooltool.designsystem.PaletteSelection
import ds.cooltool.designsystem.SwatchPalette
import ds.cooltool.designsystem.parseChooserHex
import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class SwatchPaletteTest {
    @Test fun everySensorStartsWithAPaletteColor() {
        val colors = PanelMetric.entries.map { initialSensorArgb(it) } +
            CustomPresets.all.map { initialSensorArgb(PanelMetric.newCustom(), it.key) }
        colors.forEach { assertTrue(it.toString(16), it in SwatchPalette.seeds) }
    }

    @Test fun defaultPaletteHasFourteenHuesInTwoSaturationsPlusNeutrals() {
        val tinted = SwatchPalette.seeds.take(28).map(HsvColor::from)
        assertEquals(28, SwatchPalette.seeds.take(28).distinct().size)
        // Each hue's two saturations sit together, vivid → soft.
        val groups = tinted.chunked(2)
        groups.forEach { group ->
            assertEquals(1, group.map { Math.round(it.hue / 5) }.distinct().size)
            assertTrue(group.zipWithNext { a, b -> a.saturation > b.saturation }.all { it })
        }
        // Hues cover the wheel: no 50° gap without a color.
        val hues = groups.map { it.first().hue }.sorted()
        (hues.zipWithNext { a, b -> b - a } + (360 - hues.last() + hues.first())).forEach { assertTrue(it < 50f) }
        assertEquals(listOf(0xFF000000L, DefaultSensorArgb, 0xFFFFFFFFL, DefaultBackgroundArgb, 0x6658C4F6L),
            SwatchPalette.seeds.drop(28))
        assertTrue(SwatchPalette.seeds.size <= SwatchPalette.limit)
    }

    @Test fun missingSeedsButPersistedEmptyStaysEmptyAndValuesRoundTrip() {
        assertEquals(SwatchPalette.seeds, SwatchPalette.decode(null))
        assertTrue(SwatchPalette.decode(SwatchPalette.encode(emptyList())).isEmpty())
        val colors = listOf(0L, 0x80123456L, 0xFFFFFFFFL)
        assertEquals(colors, SwatchPalette.decode(SwatchPalette.encode(colors)))
        assertEquals(listOf(0L, 0L), SwatchPalette.decode("bad-input,0,0,100000000,-1"))
    }

    @Test fun hexEntryRequiresAlpha() {
        assertEquals(0x80123456L, parseChooserHex("#80123456"))
        assertEquals(0xFF00FF00L, parseChooserHex("ff00ff00"))
        assertNull(parseChooserHex("#123456"))
        assertNull(parseChooserHex("#12345678A"))
        assertNull(parseChooserHex("#GG123456"))
    }

    private val PaletteSelection.view get() = colors to selected

    @Test fun onlyTappingHighlightsAndEditingEndsIt() {
        val start = PaletteSelection(listOf(1L, 2L, 3L))
        assertNull(start.selected)
        val tapped = start.tap(1)
        assertEquals(listOf(1L, 2L, 3L) to 1, tapped.view)
        assertEquals(listOf(1L, 2L, 3L) to null, tapped.deselect().view)
    }

    @Test fun addStoresACopyWithoutHighlightingIt() {
        val added = PaletteSelection(listOf(1L, 2L)).tap(0).add(1L)
        assertEquals(listOf(1L, 2L, 1L) to 0, added.view)
        val full = PaletteSelection((0L until 64L).toList())
        assertSame(full, full.add(100L))
    }

    @Test fun deletingKeepsOrClearsTheHighlight() {
        val s = PaletteSelection(listOf(1L, 2L, 3L), 1)
        assertEquals(listOf(1L, 3L) to null, s.remove(1).view)
        assertEquals(listOf(2L, 3L) to 0, s.remove(0).view)
        assertEquals(listOf(1L, 2L) to 1, s.remove(2).view)
    }

    @Test fun keysStayStableAcrossEdits() {
        val s = PaletteSelection(listOf(1L, 2L, 3L))
        assertEquals(listOf(0L, 2L), s.remove(1).ids)
        val added = s.remove(2).add(1L)
        assertEquals(listOf(0L, 1L, 2L), added.ids)
        assertTrue(added.reset(listOf(7L)).ids.single() !in added.ids)
    }
}
