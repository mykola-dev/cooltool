package ds.cooltool.cockpit.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.effect.well
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CockpitMotion
import ds.cooltool.cockpit.theme.CockpitShapes

/**
 * Square 52×28 switch with a metallic thumb. Pass `onCheckedChange = null` when a
 * parent row owns the toggle semantics (see [CtSwitchRow]).
 */
@Composable
fun CtSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val travel by animateFloatAsState(if (checked) 1f else 0f, motion.medium(CockpitMotion.EaseSpring), label = "switch thumb")
    val toggle = if (onCheckedChange != null) {
        Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
    } else Modifier
    Box(modifier.then(toggle).size(52.dp, 48.dp).alpha(if (enabled) 1f else .38f), contentAlignment = Alignment.Center) {
        val track = CockpitShapes.regular
        Box(
            Modifier.size(52.dp, 28.dp).then(
                if (checked) {
                    Modifier.background(Brush.verticalGradient(listOf(c.accentStrong, c.accent)), track)
                        .innerShadow(track, Shadow(4.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .2f))
                        .border(1.dp, Color.Black.copy(alpha = .3f), track)
                } else Modifier.well(track),
            ),
        ) {
            val thumb = CockpitShapes.small
            val face = if (checked) listOf(Color(0xFF24231A), Color(0xFF0C0C08)) else listOf(Color(0xFFAAB4BB), Color(0xFF6C7880))
            Box(
                Modifier.offset { IntOffset((4.dp + 24.dp * travel).roundToPx(), 4.dp.roundToPx()) }.size(20.dp)
                    .dropShadow(thumb, Shadow(3.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = .45f))
                    .background(Brush.verticalGradient(face), thumb)
                    .innerShadow(thumb, Shadow(0.dp, Color.White, offset = DpOffset(0.dp, 1.dp), alpha = if (checked) 0f else .35f)),
            )
        }
    }
}

/** 56 dp row whose whole area toggles the trailing [CtSwitch]. */
@Composable
fun CtSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    /** Optional description under the row; takes no space when null. */
    help: String? = null,
    /** A [CtChip] after [subtitle] on its line, such as what the row needs: "Needs [Shell Link]". */
    badge: String? = null,
) = Column(modifier.ctFullWidthContent()) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = LocalRowContentPadding.current),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f).alpha(if (enabled) 1f else .5f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CtText(title, Cockpit.type.body)
            if (badge != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (subtitle != null) CtText(subtitle, Cockpit.type.secondary, color = Cockpit.colors.fg2)
                CtChip(badge)
            }
            else if (subtitle != null) CtText(subtitle, Cockpit.type.secondary, color = Cockpit.colors.fg2)
        }
        CtSwitch(checked, null, enabled = enabled)
    }
    // The 56 dp row leaves ~14 dp under its title; the caption takes most of it.
    CtDescription(help, horizontal = LocalRowContentPadding.current, pull = 10.dp)
}

/**
 * Cockpit checkbox (not in the mockup; designed in its language): 20 dp square well,
 * accent gradient fill and a springing check when on.
 */
@Composable
fun CtCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val mark by animateFloatAsState(if (checked) 1f else 0f, motion.medium(CockpitMotion.EaseSpring), label = "checkbox mark")
    val fill by animateColorAsState(if (checked) c.accent else c.well, motion.short(), label = "checkbox fill")
    val toggle = if (onCheckedChange != null) {
        Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
    } else Modifier
    Box(modifier.then(toggle).size(48.dp).alpha(if (enabled) 1f else .38f), contentAlignment = Alignment.Center) {
        val shape = CockpitShapes.small
        Box(
            Modifier.size(20.dp)
                .background(
                    if (checked) Brush.verticalGradient(listOf(c.accentStrong, fill)) else Brush.verticalGradient(listOf(fill, fill)),
                    shape,
                )
                .innerShadow(shape, Shadow(3.dp, Color.Black, offset = DpOffset(0.dp, 1.dp), alpha = if (checked) .15f else .5f))
                // Like the Accent button: no dark ring around the checked face.
                .then(if (checked) Modifier else Modifier.border(1.5.dp, c.lineStrong, shape)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(14.dp).scale(.6f + .4f * mark).alpha(mark.coerceIn(0f, 1f))) {
                val w = size.width
                val path = Path().apply {
                    moveTo(w * .14f, w * .52f); lineTo(w * .40f, w * .78f); lineTo(w * .88f, w * .24f)
                }
                drawPath(path, c.onAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter))
            }
        }
    }
}

/** 48 dp row: checkbox then label; the whole row toggles. */
@Composable
fun CtCheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Optional description under the row, aligned with the label; takes no space when null. */
    help: String? = null,
) = Column(modifier.ctFullWidthContent()) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = LocalRowContentPadding.current),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CtCheckbox(checked, null, enabled = enabled)
        CtText(label, Cockpit.type.secondary, Modifier.padding(end = 8.dp).alpha(if (enabled) 1f else .5f),
            color = Cockpit.colors.fg2)
    }
    CtDescription(help, Modifier.padding(start = 48.dp), horizontal = LocalRowContentPadding.current, pull = 10.dp)
}

/** Profile radio: a circle as deliberate contrast to the square system. */
@Composable
fun CtRadioDot(selected: Boolean, modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    val ball by animateFloatAsState(if (selected) 1f else 0f, Cockpit.motion.medium(CockpitMotion.EaseSpring), label = "radio")
    Box(
        modifier.size(22.dp)
            .then(if (selected) Modifier.dropShadow(CircleShape, Shadow(10.dp, c.accentSoft)) else Modifier)
            .background(c.well, CircleShape)
            .border(2.dp, if (selected) c.accent else c.lineStrong, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(12.dp).scale(ball)) {
            drawCircle(
                Brush.radialGradient(
                    listOf(c.accentStrong, c.accent, Color(0xFF8A7A1D)),
                    center = Offset(size.width * .4f, size.height * .3f), radius = size.width * .8f,
                ),
            )
        }
    }
}

