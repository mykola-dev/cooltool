package ds.cooltool

import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogParserTest {
    @Test
    fun parsesVersionsAndNotesFromMarkdown() {
        val markdown = """
            # Changelog

            ## 0.0.2

            - Second release note.

            ## 0.0.1

            - First item.
            - Second item.
        """.trimIndent()

        assertEquals(
            listOf(
                ChangelogRelease("0.0.2", "- Second release note."),
                ChangelogRelease("0.0.1", "- First item.\n- Second item."),
            ),
            parseChangelog(markdown),
        )
    }
}
