package ds.cooltool.designsystem

import androidx.compose.ui.res.stringResource
import ds.cooltool.R
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ds.cooltool.metrics.formatArgb
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import ds.cooltool.cockpit.component.CtPaletteSwatch
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.theme.Cockpit
import kotlin.math.ceil

/**
 * Selection marks the swatch the user picked; [ids] are stable keys so
 * insertions, removals and moves animate. The trailing + tile stores a copy of the edited color.
 */
@Composable
internal fun ChooserPalette(
    colors: List<Long>, ids: List<Long>, selected: Int?, canAdd: Boolean,
    choose: (Int) -> Unit, add: () -> Unit, remove: (Int) -> Unit,
) {
    val swatch = stringResource(R.string.color_swatch)
    val deleteColor = stringResource(R.string.color_delete)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Mockup grid: 6 dp gaps; tiles never shrink below the 48 dp touch target.
        val gap = 6.dp
        // Room for the selected tile's outer accent ring (2 dp gap + 2 dp ring).
        val ring = 4.dp
        val inner = maxWidth - ring * 2
        val columns = ((inner + gap) / (48.dp + gap)).toInt().coerceAtLeast(1)
        val cell = (inner - gap * (columns - 1)) / columns
        // Unbounded ripples start at the centre: a circle matching the round tiles.
        val roundRipple = if (ds.cooltool.cockpit.theme.isTelevision)
            ds.cooltool.cockpit.theme.rememberCtIndication(androidx.compose.foundation.shape.CircleShape)
            else ripple(bounded = false, radius = cell / 2)
        val rows = ceil((colors.size + 1).toDouble() / columns).toInt()
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(ring),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxWidth().height(cell * rows + gap * (rows - 1).coerceAtLeast(0) + ring * 2),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(colors.size, key = { "swatch-${ids[it]}" }) { index ->
                val color = colors[index]
                val on = index == selected
                CtPaletteSwatch(Color(color), selected = on, modifier = Modifier.aspectRatio(1f)
                    .animateItem(fadeInSpec = tween(180), placementSpec = spring(), fadeOutSpec = tween(180))
                    .combinedClickable(
                        interactionSource = null, indication = roundRipple,
                        onClickLabel = stringResource(R.string.color_use), onClick = { choose(index) },
                        onLongClickLabel = stringResource(R.string.color_delete), onLongClick = { remove(index) })
                    .semantics {
                        this.selected = on
                        contentDescription = swatch.format(formatArgb(color))
                        customActions = listOf(CustomAccessibilityAction(deleteColor) { remove(index); true })
                    })
            }
            item(key = "add") {
                val c = Cockpit.colors
                CtPaletteSwatch(c.bg, selected = false, modifier = Modifier.aspectRatio(1f).animateItem()
                    .clickable(interactionSource = null, indication = roundRipple, enabled = canAdd, role = Role.Button, onClickLabel = stringResource(R.string.color_add), onClick = add)) {
                    CtIcon(CockpitIcon.Add, stringResource(R.string.color_add), size = 22.dp, tint = if (canAdd) c.fg2 else c.fg3.copy(alpha = .5f))
                }
            }
        }
    }
}
