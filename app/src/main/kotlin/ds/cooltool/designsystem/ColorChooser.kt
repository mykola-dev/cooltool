package ds.cooltool.designsystem

import ds.cooltool.cockpit.theme.rowWiseVerticalFocus
import androidx.compose.ui.res.stringResource
import ds.cooltool.R
import ds.cooltool.cockpit.component.CtColorRow
import ds.cooltool.cockpit.theme.Cockpit
import androidx.compose.foundation.background
import ds.cooltool.cockpit.component.vernier.Vernier

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import ds.cooltool.metrics.HsvColor
import ds.cooltool.metrics.formatArgb
import ds.cooltool.metrics.parseArgb
import kotlin.math.*

/** The setting commits once; explicit palette edits are independent app-global actions. */
@Composable
fun ColorSettingRow(
    title: String, value: Long?, fallback: Long, enabled: Boolean,
    alphaEnabled: Boolean = true,
    /** Shows a Reset icon button that clears [value] back to [fallback]. */
    resettable: Boolean = true,
    icon: ds.cooltool.cockpit.icon.CockpitIcon? = null,
    onChange: (Long?) -> Unit,
) {
    var open by rememberSaveable(value, enabled) { mutableStateOf(false) }
    val hex = formatArgb(value ?: fallback)
    CtColorRow(title, Color(value ?: fallback), hex, { open = true }, enabled = enabled,
        clickLabel = stringResource(R.string.color_open),
        onReset = if (resettable) ({ onChange(null) }) else null, resetEnabled = value != null, icon = icon)
    if (open && enabled) ColorChooser(
        title, value ?: fallback, alphaEnabled,
        dismiss = { open = false },
        apply = { open = false; onChange(it) },
        fallback = fallback, initiallyDefault = value == null,
    )
}

private val SelectionSaver = androidx.compose.runtime.saveable.listSaver<PaletteSelection, Long>(
    save = { listOf(it.selected?.toLong() ?: -1L) + it.colors + it.ids },
    restore = {
        val half = (it.size - 1) / 2
        PaletteSelection(it.subList(1, 1 + half), it[0].toInt().takeIf { i -> i >= 0 }, it.subList(1 + half, it.size))
    },
)

/** Exact entry always carries alpha: `#AARRGGBB`, with or without the `#`. */
internal fun parseChooserHex(text: String): Long? =
    text.removePrefix("#").takeIf { it.length == 8 }?.let(::parseArgb)

/**
 * Original Canvas wheel; native sliders/HEX provide non-pointer alternatives. The palette
 * changes only through + (store the current color), long tap (delete) and Reset palette; a
 * swatch is highlighted only after the user picks it, until the color is edited again.
 */
@Composable
fun ColorChooser(
    title: String, initial: Long, alphaEnabled: Boolean = true,
    dismiss: () -> Unit, apply: (Long?) -> Unit,
    fallback: Long = initial, initiallyDefault: Boolean = false,
) {
    val context = LocalContext.current.applicationContext
    fun opaque(color: Long) = if (alphaEnabled) color else color or 0xFF000000L
    val original = opaque(initial)
    var selection by rememberSaveable(stateSaver = SelectionSaver) {
        mutableStateOf(PaletteSelection(SwatchPalette.load(context)))
    }
    LaunchedEffect(selection.colors) { SwatchPalette.save(context, selection.colors) }
    var useDefault by rememberSaveable { mutableStateOf(initiallyDefault) }
    val start = remember(original) { HsvColor.from(original) }
    var hue by rememberSaveable { mutableFloatStateOf(start.hue) }
    var saturation by rememberSaveable { mutableFloatStateOf(start.saturation) }
    var brightness by rememberSaveable { mutableFloatStateOf(start.value) }
    var alpha by rememberSaveable { mutableFloatStateOf(start.alpha) }
    var hex by rememberSaveable { mutableStateOf(formatArgb(original)) }
    val hsv = HsvColor(hue, saturation, brightness, if (alphaEnabled) alpha else 1f)
    val parsed = parseChooserHex(hex)?.takeIf { alphaEnabled || it shr 24 == 255L }
    fun show(argb: Long) {
        val color = HsvColor.from(opaque(argb))
        hue = color.hue; saturation = color.saturation; brightness = color.value; alpha = color.alpha
        hex = formatArgb(opaque(argb))
    }
    fun edit(color: HsvColor) {
        useDefault = false
        hue = color.hue; saturation = color.saturation; brightness = color.value; alpha = color.alpha
        hex = formatArgb(color.argb())
        selection = selection.deselect()
    }
    SettingsEditorWindow(
        title = title, canApply = parsed != null, dismiss = dismiss,
        apply = { if (parsed != null) apply(if (useDefault) null else parsed) },
        leading = { ds.cooltool.cockpit.component.CtSwatch(Color(parsed ?: hsv.argb()), size = 40.dp) },
    ) { insets ->
            Column(Modifier.padding(insets).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
                .then(if (ds.cooltool.cockpit.theme.isTelevision) Modifier.rowWiseVerticalFocus()
                    // Nothing is below the editor: Down from its last row would wrap to the top bar.
                    .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Down) cancelFocusChange() } }
                    .focusGroup() else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Reset sits in the wheel's empty top-right corner, aligned like the sliders' Reset.
                Box(Modifier.fillMaxWidth()) {
                    HsvWheel(hsv) { h, s -> edit(hsv.copy(hue = h, saturation = s)) }
                    ds.cooltool.cockpit.component.CtResetButton(stringResource(R.string.color_reset_default), {
                        selection = selection.deselect()
                        show(fallback)
                        useDefault = true
                    }, Modifier.align(Alignment.TopEnd), enabled = !useDefault)
                }
                if (ds.cooltool.cockpit.theme.isTelevision) {
                    Vernier(hue, { edit(hsv.copy(hue = it)) }, stringResource(R.string.color_hue),
                        range = ds.cooltool.cockpit.component.vernier.VernierRange(0f, 359f), unit = "°")
                    Vernier((saturation * 100).roundToInt().toFloat(), { edit(hsv.copy(saturation = it / 100f)) },
                        stringResource(R.string.color_saturation), unit = "%")
                }
                Vernier((brightness * 100).roundToInt().toFloat(), { edit(hsv.copy(value = it / 100f)) },
                    stringResource(R.string.color_brightness), unit = "%", default = 100f, showRange = true,
                    icon = ds.cooltool.cockpit.icon.CockpitIcon.Brightness)
                if (alphaEnabled) {
                    Vernier((alpha * 100).roundToInt().toFloat(), { edit(hsv.copy(alpha = it / 100f)) },
                        stringResource(R.string.color_opacity), unit = "%", default = 100f, showRange = true,
                        icon = ds.cooltool.cockpit.icon.CockpitIcon.Opacity)
                }
                SettingsSectionDivider()
                ChooserPalette(selection.colors, selection.ids, selection.selected,
                    canAdd = parsed != null && selection.colors.size < SwatchPalette.limit,
                    add = { parsed?.let { selection = selection.add(it) } },
                    choose = { index ->
                        useDefault = false
                        selection = selection.tap(index)
                        selection.color?.let(::show)
                    },
                    remove = { index -> selection = selection.remove(index) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (ds.cooltool.cockpit.theme.isTelevision) {
                        ds.cooltool.cockpit.component.CtIconButton(ds.cooltool.cockpit.icon.CockpitIcon.Trash,
                            stringResource(R.string.color_delete), {
                                selection.selected?.let { selection = selection.remove(it) }
                            }, enabled = selection.selected != null)
                        Spacer(Modifier.weight(1f))
                    } else ds.cooltool.cockpit.component.CtHelp(stringResource(R.string.color_long_tap_delete), Modifier.weight(1f))
                    ds.cooltool.cockpit.component.CtButton(stringResource(R.string.color_reset_palette), {
                        selection = selection.reset(SwatchPalette.seeds)
                    }, style = ds.cooltool.cockpit.component.CtButtonStyle.Borderless,
                        shape = ds.cooltool.cockpit.component.CtButtonShape.Pill,
                        icon = ds.cooltool.cockpit.icon.CockpitIcon.Reset)
                }
                SettingsSectionDivider()
                ds.cooltool.cockpit.component.CtTextField(hex, { input ->
                    hex = input.take(9)
                    parseChooserHex(hex)?.takeIf { alphaEnabled || it shr 24 == 255L }?.let {
                        useDefault = false
                        val color = HsvColor.from(it)
                        hue = color.hue; saturation = color.saturation; brightness = color.value; alpha = color.alpha
                        selection = selection.deselect()
                    }
                }, "HEX #AARRGGBB", mono = true,
                    error = if (parsed == null) stringResource(R.string.color_invalid) else null)
            }
    }
}

@Composable
private fun HsvWheel(color: HsvColor, choose: (Float, Float) -> Unit) {
    val currentChoose by rememberUpdatedState(choose)
    val wheel = stringResource(R.string.color_wheel)
    // Only brightness changes the disk. Both brushes default to the canvas center
    // and the radial gradient extends to half the smaller dimension.
    val brightness = color.value
    val (hues, saturation) = remember(brightness) {
        // Scale colors directly to avoid a colored antialiased rim at 0%.
        fun dim(c: Color) = Color(c.red * brightness, c.green * brightness, c.blue * brightness, c.alpha)
        Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan,
            Color.Blue, Color.Magenta, Color.Red).map(::dim)) to
            Brush.radialGradient(listOf(dim(Color.White), Color.Transparent))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Canvas(Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun select(point: Offset) {
                val radius = min(size.width, size.height) / 2f
                val x = point.x - size.width / 2f; val y = point.y - size.height / 2f
                val hue = ((atan2(y, x) * 180f / PI.toFloat()) + 360f) % 360f
                currentChoose(hue, (hypot(x, y) / radius).coerceIn(0f, 1f))
            }
            // Corners belong to vertical scrolling, not to the disk.
            val center = Offset(size.width / 2f, size.height / 2f)
            if ((down.position - center).getDistance() <= min(size.width, size.height) / 2f) {
                down.consume()
                select(down.position)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed) break
                    select(change.position); change.consume()
                }
            }
        }
    }.semantics { contentDescription = wheel }) {
        val radius = size.minDimension / 2
        drawCircle(hues)
        drawCircle(saturation)
        val angle = color.hue * PI / 180
        val point = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (color.saturation * radius)
        drawCircle(Color.Black, 7.dp.toPx(), point, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, 7.dp.toPx(), point, style = Stroke(1.5f.dp.toPx()))
    }
    }
}
