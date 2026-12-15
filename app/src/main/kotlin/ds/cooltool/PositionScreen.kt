package ds.cooltool

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtDivider
import ds.cooltool.cockpit.component.CtSegment
import ds.cooltool.cockpit.component.CtSegmented
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtJoystick
import ds.cooltool.cockpit.component.CtSectionHeader
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.engine.PositionEditState
import ds.cooltool.engine.PositionEditor
import ds.cooltool.engine.PositionError
import ds.cooltool.metrics.PanelOrientation
import ds.cooltool.metrics.PanelPosition
import ds.cooltool.metrics.PositionTravel
import ds.cooltool.metrics.PositionVector
import ds.cooltool.overlay.PanelSpace
import kotlin.math.abs

@Composable
internal fun PositionScreen(
    state: PositionEditState,
    editor: PositionEditor,
    space: PanelSpace?,
    ensurePanel: () -> Unit = {},
) {
    val positions = state.draft ?: return
    val orientation = currentPanelOrientation()
    val position = positions[orientation]
    val move = rememberPanelMove(editor, space)
    val enabled = (editor.liveSave || !state.saving) && state.error != PositionError.Conflict
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CtSectionHeader(stringResource(R.string.position_header))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PositionJoystick(
                enabled,
                stringResource(R.string.position_value, (position.x * 100).toInt(), (position.y * 100).toInt()),
                move, ensurePanel,
            )
        }
        PositionActions(state, editor, enabled)
        CtDivider(bleed = SettingsGeometry.pagePadding)
        QuickAlignment(position, enabled) { x, y ->
            ensurePanel()
            editor.align(orientation, x, y)
        }
    }
}

@Composable
private fun currentPanelOrientation(): PanelOrientation =
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) PanelOrientation.Landscape
    else PanelOrientation.Portrait

@Composable
private fun positionTravel(space: PanelSpace?, orientation: PanelOrientation): PositionTravel {
    val configuration = LocalConfiguration.current
    // With no measured host, edit relative coordinates using the screen extent.
    // Do not start an overlay or compose a second panel just to measure a preview.
    return space?.takeIf { it.orientation == orientation }?.travel ?: PositionTravel(
        configuration.screenWidthDp.toDouble(), configuration.screenHeightDp.toDouble(),
    )
}

/** Moves the panel of the current orientation by a vector in travel units. */
@Composable
internal fun rememberPanelMove(editor: PositionEditor, space: PanelSpace?): (PositionVector) -> Unit {
    val orientation = currentPanelOrientation()
    val travel = positionTravel(space, orientation)
    return { vector -> editor.move(orientation, travel, vector.x, vector.y) }
}

/**
 * Drives [onMove] frame by frame from a held joystick [deflection] (unit disk) as panel
 * velocity; [onStart] runs before the first non-zero step. `null` stops driving at once,
 * never following the handle's visual return animation.
 */
@Composable
internal fun PositionDrive(
    deflection: State<PositionVector?>, onMove: (PositionVector) -> Unit,
    onStart: () -> Unit = {}, enabled: Boolean = true,
) {
    val move by rememberUpdatedState(onMove)
    val start by rememberUpdatedState(onStart)
    val held by remember(deflection) { deflection.isHeld() }
    val pressed = enabled && held
    LaunchedEffect(deflection, pressed) {
        if (!pressed) return@LaunchedEffect
        var previous = withFrameNanos { it }
        var started = false
        while (true) {
            val now = withFrameNanos { it }
            // Release cancels the effect. A brief null before recomposition must not
            // permanently stop the loop if the next press has already arrived.
            val elapsed = (now - previous) / 1_000_000_000.0
            previous = now
            val vector = deflection.value ?: continue
            val delta = vector.displacement(elapsed)
            if (delta != PositionVector.Zero) {
                if (!started) { start(); started = true }
                move(delta)
            }
        }
    }
}

/**
 * Quick alignment presets (mockup `align-h` / `align-v`). The selection is derived from
 * the stored position: an axis shows a preset only while the panel sits exactly at that
 * edge or centre, so moving it with the joystick clears the selection (liquid drain).
 */
@Composable
private fun QuickAlignment(position: PanelPosition, enabled: Boolean, align: (Double?, Double?) -> Unit) {
    CtSectionHeader(stringResource(R.string.position_quick))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CtSegmented(
            listOf(CtSegment(0.0, stringResource(R.string.align_left), CockpitIcon.AlignLeft), CtSegment(.5, stringResource(R.string.align_center), CockpitIcon.AlignCenter),
                CtSegment(1.0, stringResource(R.string.align_right), CockpitIcon.AlignRight)),
            alignmentPreset(position.x), { align(it, null) }, stringResource(R.string.position_horizontal), fill = true, enabled = enabled,
        )
        CtSegmented(
            listOf(CtSegment(0.0, stringResource(R.string.align_top), CockpitIcon.AlignTop), CtSegment(.5, stringResource(R.string.align_center), CockpitIcon.AlignMiddle),
                CtSegment(1.0, stringResource(R.string.align_bottom), CockpitIcon.AlignBottom)),
            alignmentPreset(position.y), { align(null, it) }, stringResource(R.string.position_vertical), fill = true, enabled = enabled,
        )
    }
}

/** The preset fraction an axis sits on, or null once it was moved off every preset. */
internal fun alignmentPreset(fraction: Double): Double? =
    listOf(0.0, .5, 1.0).firstOrNull { abs(fraction - it) < 1e-6 }

@Composable
private fun PositionActions(
    state: PositionEditState, editor: PositionEditor, enabled: Boolean,
) {
    if (state.error == PositionError.Save) {
        CtText(stringResource(R.string.position_not_saved), Cockpit.type.secondary, color = Cockpit.colors.critical)
        CtButton(stringResource(R.string.action_retry), editor::apply, enabled = !state.saving, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
    }
    if (state.error == PositionError.Conflict) {
        CtText(stringResource(R.string.profile_changed_elsewhere), Cockpit.type.secondary, color = Cockpit.colors.critical)
        CtButton(stringResource(R.string.action_reload_profile), editor::reloadSaved, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
    }
    if (!editor.liveSave) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CtButton(stringResource(if (state.saving) R.string.action_saving else R.string.action_apply),
                editor::apply, enabled = enabled, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill)
            CtButton(stringResource(R.string.action_cancel), editor::cancel, enabled = enabled,
                style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
        }
    }
}

/** Cockpit joystick; the deflection drives panel velocity frame by frame while held. */
@Composable
private fun PositionJoystick(
    enabled: Boolean, positionDescription: String, onMove: (PositionVector) -> Unit,
    ensurePanel: () -> Unit,
) {
    val deflection = remember { mutableStateOf<PositionVector?>(null) }
    var controllerEditing by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(controllerEditing) { controllerEditing = false }
    val ensure by rememberUpdatedState(ensurePanel)
    PositionDrive(deflection, onMove, ensurePanel, enabled)
    CtJoystick(
        contentDescription = stringResource(R.string.position_joystick),
        onDeflection = { vector ->
            deflection.value = vector?.let { PositionVector(it.x.toDouble(), it.y.toDouble()).unitDisk() }
        },
        enabled = enabled,
        controllerEditing = controllerEditing,
        onControllerEditingChange = { controllerEditing = it },
        stateDescription = positionDescription,
        onNudge = { dx, dy ->
            ensure()
            onMove(PositionVector(dx.toDouble(), dy.toDouble()))
        },
    )
}
