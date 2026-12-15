package ds.cooltool

import androidx.compose.ui.graphics.Color
import ds.cooltool.designsystem.dropZoneFill
import org.junit.Assert.assertEquals
import org.junit.Test

class DropZoneStyleTest {
    @Test fun activeTargetUsesTheExactOutlineColorInBothEditors() {
        listOf(Color(0xFFAC7373), Color.Cyan).forEach { outline ->
            assertEquals(outline, dropZoneFill(outline, highlighted = true, enabled = true))
            assertEquals(Color.Transparent, dropZoneFill(outline, highlighted = false, enabled = true))
            assertEquals(Color.Transparent, dropZoneFill(outline, highlighted = true, enabled = false))
        }
    }
}
