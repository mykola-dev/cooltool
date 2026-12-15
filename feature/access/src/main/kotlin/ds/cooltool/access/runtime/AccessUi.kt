package ds.cooltool.access.runtime

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtStateBox
import ds.cooltool.cockpit.component.CtStateTone
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.icon.CockpitIcon

/**
 * What the screens need of the access system: the current states, the handlers' words, and ways to
 * ask. The host activity provides it through [LocalAccess].
 */
@Immutable
class AccessUi(
    val states: Map<Access, AccessState>,
    private val handlers: (Access) -> AccessHandler,
    /** Asks for one access now (the system dialog, settings page or CoolTool's own screen). */
    val request: (Access) -> Unit,
    /**
     * Asks for what [PanelMetric] needs with its current settings, when the sensor is on: called
     * after switching it on, adding it to the panel or choosing a method that needs more.
     */
    val requestFor: (PanelMetric) -> Unit,
    /** A tap on an access in Advanced: its system page, not a request. */
    val openSettings: (Access) -> Unit,
) {
    fun handler(access: Access) = handlers(access)
    fun state(access: Access): AccessState = states[access] ?: AccessState.Missing
}

val LocalAccess = compositionLocalOf<AccessUi?> { null }

/**
 * One box per access in [accesses] that is not granted: icon, what it is for and one button.
 * Shows nothing when everything is allowed. Used under the sensor switch.
 */
@Composable
fun AccessGate(
    accesses: Set<Access>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onRequest: ((Access) -> Unit)? = null,
    /** Replaces the handler's explanation for an access; null keeps it. */
    explanation: ((Access) -> String?)? = null,
) {
    val ui = LocalAccess.current ?: return
    // Nothing missing: no empty node, which a spaced settings column would pad like a row.
    if (accesses.all { ui.state(it).granted }) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        accesses.forEach { access ->
            key(access) {
                val handler = ui.handler(access)
                val state = ui.state(access)
                AccessBanner(!state.granted, handler.icon, stringResource(handler.needsTitle),
                    (state as? AccessState.Unsupported)?.reason ?: explanation?.invoke(access) ?: stringResource(handler.explanation),
                    if (state is AccessState.Unsupported) null else stringResource(handler.actionLabel),
                    { (onRequest ?: ui.request)(access) }, enabled,
                    if (state is AccessState.Unsupported) CtStateTone.Down else CtStateTone.Stale)
            }
        }
    }
}

/** The same animated access UI for runtime grants and transient system-consent sessions. */
@Composable
fun AccessBanner(visible: Boolean, icon: CockpitIcon, title: String, subtitle: String,
    action: String?, onAction: () -> Unit = {}, enabled: Boolean = true, tone: CtStateTone = CtStateTone.Stale,
) {
    val motion = Cockpit.motion
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = visible
    AnimatedVisibility(visibleState = visibility,
        enter = expandVertically(motion.medium(), expandFrom = Alignment.Top) + fadeIn(motion.short()),
        exit = shrinkVertically(motion.medium(), shrinkTowards = Alignment.Top) + fadeOut(motion.short()),
    ) {
        CtStateBox(icon, title, subtitle = subtitle, tone = tone, actions = if (action == null) null else {
            { CtButton(action, onAction, enabled = enabled, modifier = Modifier.align(Alignment.End),
                style = CtButtonStyle.Accent, shape = CtButtonShape.Pill) }
        })
    }
}

/** Advanced tab: every access with its status, from the same handlers; a tap opens its system page. */
@Composable
fun AccessList(context: android.content.Context, modifier: Modifier = Modifier, excluded: Set<Access> = emptySet()) {
    val ui = LocalAccess.current ?: return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Access.entries.forEach { access ->
            if (access in excluded) return@forEach
            val handler = ui.handler(access)
            val state = ui.state(access)
            CtStateBox(
                handler.icon, stringResource(handler.title), subtitle = handler.status(context, state),
                tone = when {
                    state.granted -> CtStateTone.Normal
                    state is AccessState.Unsupported || handler.critical -> CtStateTone.Down
                    else -> CtStateTone.Stale
                },
                onClick = { ui.openSettings(access) },
            )
        }
    }
}
