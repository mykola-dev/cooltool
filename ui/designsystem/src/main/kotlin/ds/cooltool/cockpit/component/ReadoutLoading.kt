package ds.cooltool.cockpit.component

import androidx.compose.ui.res.stringResource
import ds.cooltool.cockpit.R
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.CtTextStyle

private val LocalReadoutPhase = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

/** A single animation clock for visible waiting readouts; no per-row timer or recomposition. */
@Composable
fun CtReadoutLoadingGroup(active: Boolean, content: @Composable () -> Unit) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // One State for the group's lifetime: providing a new one would recompose the whole content,
    // since the local is static, whenever a row starts or stops waiting.
    val phase = remember { mutableFloatStateOf(0f) }
    val running = active && !Cockpit.motion.reduced && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(running) {
        if (!running) {
            phase.floatValue = 0f
            return@LaunchedEffect
        }
        val start = withFrameMillis { it }
        while (true) withFrameMillis { phase.floatValue = ((it - start) % 1200L).toFloat() }
    }
    CompositionLocalProvider(LocalReadoutPhase provides phase, content = content)
}

/** `dashes-white` from sensor-loading-lab.html: en dashes, 1.2 s linear pulse, 0.2 s stagger. */
@Composable
fun CtReadoutLoading(modifier: Modifier = Modifier, style: CtTextStyle = Cockpit.type.data) {
    val phase = LocalReadoutPhase.current
    val color = Cockpit.colors.fg
    val measurer = rememberTextMeasurer()
    val dash = remember(measurer, style) { measurer.measure("–", style.style) }
    val density = LocalDensity.current
    val loading = stringResource(R.string.loading)
    val scale = style.style.fontSize.value / Cockpit.type.data.style.fontSize.value
    val gap = 3.dp * scale
    val width = with(density) { dash.size.width.toDp() * 3 + gap * 2 }
    val height = with(density) { dash.size.height.toDp() }
    Canvas(modifier.size(width, height).semantics {
        contentDescription = loading
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }) {
        repeat(3) { index ->
            val fraction = ((phase.value - index * 200f + 1200f) % 1200f) / 1200f
            val alpha = when {
                fraction < .15f -> .2f + .8f * fraction / .15f
                fraction < .5f -> 1f - .8f * (fraction - .15f) / .35f
                else -> .2f
            }
            drawText(dash, color = color.copy(alpha = alpha),
                topLeft = Offset(index * (dash.size.width + gap.toPx()), 0f))
        }
    }
}
