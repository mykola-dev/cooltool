package ds.cooltool.cockpit.icon

import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitIconTest {
    @Test
    fun everyPathParses() {
        CockpitIcon.entries.forEach { icon ->
            val nodes = PathParser().parsePathString(icon.path).toNodes()
            assertTrue("${icon.name} has no path nodes", nodes.isNotEmpty())
        }
    }

    @Test
    fun absoluteCoordinatesStayOnTheGrid() {
        // Uppercase commands carry absolute coordinates; arc radii/flags are skipped.
        val command = Regex("""([MLHVCSQTZ])([^A-Za-z]*)""")
        CockpitIcon.entries.forEach { icon ->
            command.findAll(icon.path).forEach { match ->
                val numbers = Regex("""-?\d*\.?\d+""").findAll(match.groupValues[2]).map { it.value.toFloat() }
                numbers.forEach { value ->
                    assertTrue("${icon.name} leaves the 24 dp grid: $value", value in 0f..24f)
                }
            }
        }
    }

    @Test
    fun catalogGroupsCoverEveryIconOnce() {
        val grouped = CockpitIcon.groups.flatMap { it.second }
        assertEquals(CockpitIcon.entries.toSet(), grouped.toSet())
        assertEquals(grouped.size, grouped.toSet().size)
    }

    @Test
    fun onlyLayoutModesAreFilled() {
        assertEquals(
            setOf(CockpitIcon.Rows, CockpitIcon.Columns, CockpitIcon.Flow),
            CockpitIcon.entries.filter { it.filled }.toSet(),
        )
    }
}
