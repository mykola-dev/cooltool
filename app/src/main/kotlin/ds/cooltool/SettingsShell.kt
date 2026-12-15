package ds.cooltool

import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import ds.cooltool.cockpit.theme.focusEntersAt
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.cooltool.overlay.PanelState
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.zIndex
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit

internal enum class SettingsTab(@androidx.annotation.StringRes val title: Int, val icon: CockpitIcon) {
    Panel(R.string.tab_panel, CockpitIcon.Panel), Sensors(R.string.tab_sensors, CockpitIcon.Sensors),
    Profiles(R.string.tab_profiles, CockpitIcon.Profiles), Advanced(R.string.tab_advanced, CockpitIcon.Advanced),
}


@Composable
internal fun SettingsBottomBar(
    selected: SettingsTab,
    onSelect: (SettingsTab) -> Unit,
    navigationEnabled: Boolean,
    panel: PanelState,
    powerEnabled: Boolean,
    onPower: () -> Unit,
    onPowerHold: () -> Unit = {},
    onPowerDeflection: ((Offset?) -> Unit)? = null,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The Power lens doubles as a joystick (long press): shared so the bar light follows it.
    val powerHandle = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var barHeight by remember { mutableIntStateOf(0) }
    val barShadow = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(153, 0, 0, 0) }
    }
    // Reach: the lens may travel until its edge passes the screen bottom by [PowerReachOvershoot].
    val powerReach = with(density) {
        (barHeight.toDp() - Cockpit.sizes.power + PowerReachOvershoot).coerceAtLeast(Cockpit.sizes.power / 2)
    }
    // Held as a joystick: the well opens under the lens and the destinations dim to 30 %
    // (mockup variant A: in 240 ms ease-out, out 160 ms ease-in).
    var mega by remember { mutableStateOf(false) }
    val megaReveal = animateFloatAsState(
        if (mega) 1f else 0f,
        if (mega) motion.tween(240, ds.cooltool.cockpit.theme.CockpitMotion.EaseOut)
        else motion.tween(160, ds.cooltool.cockpit.theme.CockpitMotion.EaseIn),
        label = "mega well",
    )
    val running = panel == PanelState.Attached || panel == PanelState.Suspended
    // Light cast onto the bar: the lit Power lens warms the cradle, and the active
    // destination throws a pool of accent light that slides to the new item.
    val powerLight by animateFloatAsState(if (running) 1f else 0f, motion.long(), label = "power light")
    val navSlot by animateFloatAsState(selected.ordinal.toFloat(), motion.medium(), label = "nav light")
    // The bar surface runs under the system navigation area; only the items are inset.
    // One focus group with the power lens, so Left/Right reach it between the destinations;
    // entering from the page lands on the last focused item, first the current destination.
    val navFocus = remember { SettingsTab.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
    val lensSkipped = remember { booleanArrayOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Box(Modifier.fillMaxWidth().onSizeChanged { barHeight = it.height }.focusEntersAt(navFocus[selected])) {
        Spacer(Modifier.matchParentSize().drawWithCache {
            // Cradle concentric with the Power FAB (68 dp, centre 34 dp below the bar box
            // top): an even 6 dp gap all round, joined to the bar edge by 8 dp fillets.
            val top = 35.dp.toPx()
            val cy = Cockpit.sizes.power.toPx() / 2
            val r = Cockpit.sizes.power.toPx() / 2 + 6.dp.toPx()
            val f = 8.dp.toPx()
            val d = 1.dp.toPx()
            val x = size.width / 2
            val fy = top + f
            val dx = kotlin.math.sqrt((r + f) * (r + f) - (fy - cy) * (fy - cy))
            fun deg(y: Float, x: Float) = Math.toDegrees(kotlin.math.atan2(y, x).toDouble()).toFloat()
            val toLeft = deg(fy - cy, -dx) // notch centre → left fillet centre
            val toRight = deg(fy - cy, dx)
            fun box(cx: Float, cy: Float, radius: Float) =
                androidx.compose.ui.geometry.Rect(Offset(cx, cy), radius)
            val edge = Path().apply {
                moveTo(0f, top)
                lineTo(x - dx, top)
                arcTo(box(x - dx, fy, f), -90f, (toLeft - 180f) - (-90f), false)
                arcTo(box(x, cy, r), toLeft, toRight - toLeft, false)
                arcTo(box(x + dx, fy, f), toRight - 180f, 270f - (toRight + 180f), false)
                lineTo(size.width, top)
            }
            val body = Path().apply {
                addPath(edge)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            val surface = Brush.verticalGradient(listOf(c.navTop, c.navBottom), startY = top)
            val border = Stroke(d)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                barShadow.maskFilter = android.graphics.BlurMaskFilter(11.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            onDrawBehind {
                // `filter: drop-shadow(0 -6px 14px rgba(0,0,0,.6))`: the blurred bar outline itself,
                // so the shadow follows the edge down into the cradle instead of running straight.
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    // Blur mask filters are hardware-accelerated from API 28 only.
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.save()
                        canvas.nativeCanvas.translate(0f, -6.dp.toPx())
                        canvas.nativeCanvas.drawPath(body.asAndroidPath(), barShadow)
                        canvas.nativeCanvas.restore()
                    }
                } else {
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .45f)),
                        startY = top - 20.dp.toPx(), endY = top), Offset(0f, top - 20.dp.toPx()), Size(size.width, 20.dp.toPx()))
                }
                drawPath(body, surface)
                clipPath(body) {
                    val inset = 4.dp.toPx()
                    val gap = 80.dp.toPx()
                    val item = (size.width - inset * 2 - gap) / 4
                    val slot = navSlot
                    val cx = inset + item * (slot + .5f) + if (slot > 1f) gap * (slot - 1f).coerceAtMost(1f) else 0f
                    val pool = 56.dp.toPx()
                    drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = .10f), Color.Transparent),
                        Offset(cx, top), pool), pool, Offset(cx, top))
                    // The lens light travels with the lens while it is used as a joystick.
                    val lamp = Offset(x, cy) + powerHandle.value
                    if (powerLight > 0f) {
                        val glow = 96.dp.toPx()
                        drawCircle(Brush.radialGradient(listOf(c.powerGlow.copy(alpha = .22f), c.powerGlow.copy(alpha = .06f), Color.Transparent),
                            lamp, glow), glow, lamp, alpha = powerLight)
                    }
                }
                drawPath(edge, Color.White.copy(alpha = .09f), style = border)
                if (powerLight > 0f) drawPath(edge, Brush.radialGradient(listOf(c.powerGlow.copy(alpha = .55f), Color.Transparent),
                    Offset(x, cy) + powerHandle.value, r + 24.dp.toPx()), style = border, alpha = powerLight)
            }
        })
        Row(
            Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - .7f * megaReveal.value }.navigationBarsPadding()
                .padding(start = 4.dp, end = 4.dp, top = 35.dp)
                .selectableGroup()
                // Up from a destination goes to the page, not to the lens raised beside it.
                .onPreviewKeyEvent { event ->
                    if (event.key != androidx.compose.ui.input.key.Key.DirectionUp) return@onPreviewKeyEvent false
                    if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                        lensSkipped[0] = true
                        focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                        lensSkipped[0] = false
                    }
                    true
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsTab.entries.take(2).forEach { tab ->
                NavigationItem(tab, selected, navigationEnabled, { onSelect(tab) },
                    Modifier.weight(1f).focusRequester(navFocus.getValue(tab)))
            }
            Spacer(Modifier.width(80.dp))
            SettingsTab.entries.drop(2).forEach { tab ->
                NavigationItem(tab, selected, navigationEnabled, { onSelect(tab) },
                    Modifier.weight(1f).focusRequester(navFocus.getValue(tab)))
            }
        }
        // The well spans the lens travel plus the lens radius, centred on the resting lens
        // and drawn over the bar, so its rim is exactly where the lens stops.
        val well = powerReach * 2 + Cockpit.sizes.power
        PowerWell(megaReveal, Modifier.align(Alignment.TopCenter).layout { measurable, _ ->
            val slot = Cockpit.sizes.power.roundToPx()
            val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(well.roundToPx(), well.roundToPx()))
            layout(slot, slot) { placeable.place((slot - placeable.width) / 2, (slot - placeable.height) / 2) }
        })
        // Last child: the lens draws over the bar (and the page above it) while dragged.
        Box(Modifier.align(Alignment.TopCenter)) {
            PowerButton(panel, powerEnabled, onPower, { mega = true; onPowerHold() },
                { vector -> if (vector == null) mega = false; onPowerDeflection?.invoke(vector) },
                powerReach, powerHandle, Modifier.focusProperties { canFocus = !lensSkipped[0] })
        }
    }
}

@Composable
private fun PowerWell(reveal: androidx.compose.runtime.State<Float>, modifier: Modifier) {
    ds.cooltool.cockpit.component.CtJoystickWell(reveal.value, modifier)
}

@Composable
internal fun SettingsToolbar(
    title: String, enabled: Boolean, back: (() -> Unit)? = null,
    /** Replaces the subpage title, e.g. with a live sensor header; the bar grows to fit it. */
    header: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Cockpit.colors
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(c.navBottom, c.navTop)))
            .statusBarsPadding()
            .then(if (header != null && back != null) Modifier.heightIn(min = Cockpit.sizes.bar) else Modifier.height(Cockpit.sizes.bar))
            .padding(start = if (back != null) 4.dp else 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back != null) {
            CtIconButton(CockpitIcon.Back, stringResource(R.string.action_back), back, enabled = enabled)
            if (header != null) header()
            else CtText(title, Cockpit.type.title, Modifier.weight(1f).padding(start = 4.dp), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        } else {
            BrandMark(Modifier.padding(end = 10.dp))
            // Mockup `.brand`: "CoolTool" in the brand face, the version as accent data
            // text on the same baseline, 8 dp apart. Read as one heading by TalkBack.
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading(); contentDescription = title }) {
                CtText(androidx.compose.ui.res.stringResource(R.string.toolbar_brand_name), Cockpit.type.brand,
                    Modifier.alignByBaseline(), maxLines = 1)
                CtText(androidx.compose.ui.res.stringResource(R.string.toolbar_brand_version), Cockpit.type.data,
                    Modifier.alignByBaseline().padding(start = 8.dp), color = Cockpit.colors.accent, maxLines = 1)
            }
        }
        actions()
    }
}

/** Five ascending bars: the CoolTool mark from the Cockpit mockup. */
@Composable
private fun BrandMark(modifier: Modifier = Modifier) {
    val accent = Cockpit.colors.accent
    Canvas(modifier.size(23.dp, 18.dp)) {
        val s = size.height / 18f
        listOf(0f to 11f, 5f to 6f, 10f to 0f, 15f to 8f, 20f to 4f).forEach { (x, y) ->
            drawRoundRect(accent, Offset(x * s, y * s), Size(3 * s, (18 - y) * s), CornerRadius(.75f * s))
        }
    }
}

/** Tab strip continuing the top bar surface, casting the bar's shadow onto content. */
@Composable
internal fun Modifier.cockpitTabBar(): Modifier {
    val c = Cockpit.colors
    return zIndex(1f)
        .dropShadow(RectangleShape, Shadow(18.dp, Color.Black, spread = (-8).dp, offset = DpOffset(0.dp, 8.dp), alpha = .8f))
        .background(c.navTop)
        .drawWithContent { drawContent(); drawRect(c.line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
}

@Composable
private fun NavigationItem(
    tab: SettingsTab, selected: SettingsTab, enabled: Boolean, click: () -> Unit, modifier: Modifier,
) {
    val c = Cockpit.colors
    val motion = Cockpit.motion
    val current = tab == selected
    val color by animateColorAsState(
        when { !enabled -> c.fg3.copy(alpha = .45f); current -> c.accent; else -> c.fg3 },
        motion.short(), label = "nav item",
    )
    // Mockup `.nav-item::before` (+10 % on request): a 31 × 2.2 dp accent bar scaling in from the center, its
    // light a soft 10 dp blur (`box-shadow: 0 0 10px accent`) drawn unclipped.
    val bar by animateFloatAsState(if (current) 1f else 0f, motion.medium(), label = "nav bar")
    Box(
        modifier.heightIn(min = Cockpit.sizes.nav)
            .selectable(current, interactionSource = null,
                // Standard Android ripple, bounded to the item (maintainer request).
                indication = androidx.compose.foundation.LocalIndication.current,
                enabled = enabled, role = Role.Tab, onClick = click),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = Cockpit.sizes.nav).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            CtIcon(tab.icon, null, size = 24.dp, tint = color)
            // 10 sp instead of the mockup's 11 sp (maintainer request).
            val nav = Cockpit.type.nav
            CtText(stringResource(tab.title), nav.copy(style = nav.style.copy(fontSize = 10.sp, lineHeight = 13.sp)), color = color, maxLines = 1)
        }
        if (bar > 0f) Box(
            Modifier.align(Alignment.TopCenter).size(31.dp, 2.2.dp)
                .graphicsLayer { scaleX = bar; alpha = bar }
                .dropShadow(RectangleShape, Shadow(10.dp, c.accent, alpha = .7f))
                .background(c.accent),
        )
    }
}

@Composable
private fun PowerButton(
    panel: PanelState, enabled: Boolean, click: () -> Unit, hold: () -> Unit,
    deflection: ((Offset?) -> Unit)?, reach: androidx.compose.ui.unit.Dp,
    handle: Animatable<Offset, androidx.compose.animation.core.AnimationVector2D>,
    modifier: Modifier = Modifier,
) {
    val running = panel == PanelState.Attached || panel == PanelState.Suspended
    val stoppingAction = running || panel == PanelState.Starting
    val state = powerStateDescription(panel)
    ds.cooltool.cockpit.component.CtPowerButton(
        on = running, onClick = click,
        contentDescription = stringResource(if (stoppingAction) R.string.power_stop else R.string.power_start),
        modifier = modifier.padding(horizontal = 5.dp),
        stateDescription = state, enabled = enabled,
        transitioning = panel == PanelState.Starting || panel == PanelState.Stopping,
        dragRadius = reach, onHold = hold, onDeflection = deflection, handle = handle,
    )
}

@Composable
private fun powerStateDescription(panel: PanelState): String = stringResource(when (panel) {
        PanelState.Attached -> R.string.power_attached
        PanelState.Suspended -> R.string.power_suspended
        PanelState.Starting -> R.string.power_starting
        PanelState.Stopping -> R.string.power_stopping
        PanelState.PermissionRequired -> R.string.power_permission
        PanelState.StartFailed -> R.string.power_failed
        PanelState.Off -> R.string.power_off
    })

/** How far past the screen bottom the Power lens edge may be dragged (a roomier reach). */
private val PowerReachOvershoot = 16.dp

@Composable
internal fun SettingsRouteCard(tab: SettingsTab, title: String, subtitle: String, enabled: Boolean, open: () -> Unit) {
    Surface(
        onClick = open, enabled = enabled, shape = RoundedCornerShape(5.dp),
        color = Cockpit.colors.surface2, modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CtIcon(tab.icon, null, size = 24.dp, tint = if (enabled) Cockpit.colors.accent else Cockpit.colors.fg3)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, color = Cockpit.colors.fg2, style = MaterialTheme.typography.bodySmall)
            }
            CtIcon(CockpitIcon.Chevron, null, Modifier.rotate(-90f), size = 20.dp, tint = Cockpit.colors.fg3)
        }
    }
}
