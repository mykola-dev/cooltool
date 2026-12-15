package ds.cooltool.cockpit.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit

enum class CtChipTone { Neutral, Accent, Positive, Critical }

/** Mockup `.chip`: 20 dp caps status tag; display only, not a touch target. */
@Composable
fun CtChip(text: String, modifier: Modifier = Modifier, tone: CtChipTone = CtChipTone.Neutral, icon: CockpitIcon? = null) {
    val c = Cockpit.colors
    val shape = Cockpit.shapes.small
    val (content, fill, ring) = when (tone) {
        CtChipTone.Neutral -> Triple(c.fg2, c.surface2, c.lineStrong)
        CtChipTone.Accent -> Triple(c.accent, c.accentSoft, c.accent.copy(alpha = .5f))
        CtChipTone.Positive -> Triple(c.positive, Color.Transparent, c.positive.copy(alpha = .45f))
        CtChipTone.Critical -> Triple(c.critical, Color.Transparent, c.critical.copy(alpha = .45f))
    }
    Row(
        modifier.height(20.dp).background(fill, shape).border(1.dp, ring, shape).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { CtIcon(it, null, size = 12.dp, tint = content) }
        CtText(text, Cockpit.type.chip, color = content, maxLines = 1)
    }
}
