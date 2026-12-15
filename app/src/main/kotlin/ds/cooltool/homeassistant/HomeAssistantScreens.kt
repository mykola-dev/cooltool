package ds.cooltool.homeassistant

import androidx.compose.ui.res.stringResource
import ds.cooltool.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.text
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtCheckboxRow
import ds.cooltool.cockpit.component.CtErrorBox
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtLoading
import ds.cooltool.cockpit.component.CtMenu
import ds.cooltool.cockpit.component.CtMenuItem
import ds.cooltool.cockpit.component.CtSectionHeader
import ds.cooltool.cockpit.component.CtStateBox
import ds.cooltool.cockpit.component.CtStateTone
import ds.cooltool.cockpit.component.CtSubheader
import ds.cooltool.cockpit.component.CtTextField
import ds.cooltool.cockpit.effect.well
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.icon.CtIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.designsystem.LocalBottomBarInset
import ds.cooltool.designsystem.SettingsGeometry
import ds.cooltool.metrics.HomeAssistantEntity
import ds.cooltool.metrics.HomeAssistantEntityRef
import ds.cooltool.metrics.HomeAssistantFailure
import ds.cooltool.metrics.HomeAssistantServer
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.search
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** What custom sensor pages need from Home Assistant: the server state, entity lookups and navigation. */
internal class HomeAssistantUi(
    val configured: Boolean,
    val entity: suspend (String) -> HomeAssistantEntity,
    val openPicker: (PanelMetric) -> Unit,
    val openSetup: () -> Unit,
)

internal val LocalHomeAssistant = staticCompositionLocalOf<HomeAssistantUi?> { null }

private sealed interface Check {
    data object Idle : Check
    data object Running : Check
    data object Connected : Check
    data class Failed(val problem: ds.cooltool.metrics.Problem) : Check
}

/**
 * Advanced › Home Assistant: the server address and a long-lived access token, both live-saved, and
 * a check against `/api/` whenever they change. The saved token is never shown again, only replaced.
 */
@Composable
internal fun HomeAssistantScreen(settings: HomeAssistantSettings, connection: HomeAssistantConnection, client: HomeAssistantClient) {
    val focus = LocalFocusManager.current
    var address by remember { mutableStateOf(settings.address) }
    var addressFocused by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var editingToken by remember { mutableStateOf(settings.token.isEmpty()) }
    var check by remember { mutableStateOf<Check>(Check.Idle) }
    var attempt by remember { mutableStateOf(0) }

    CtSectionHeader(stringResource(R.string.ha_server))
    val addressError = HomeAssistantServer.addressProblem(address)?.takeIf { address.isNotBlank() }?.text()
    fun saveAddress() { if (address.trim() != settings.address) connection.setAddress(address) }
    CtTextField(address, { if (it.length <= HomeAssistantServer.MaxAddress) address = it }, stringResource(R.string.ha_address),
        Modifier.onFocusChanged { state ->
            if (addressFocused && !state.hasFocus) saveAddress()
            addressFocused = state.hasFocus
        },
        error = addressError, mono = true, placeholder = "http://homeassistant.local:8123",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { saveAddress(); focus.clearFocus() }),
        onClear = { address = "" })
    val typedTokenValid = token.isNotBlank() && HomeAssistantServer.tokenProblem(token) == null
    fun saveToken() {
        if (!typedTokenValid) return
        connection.setToken(token)
        token = ""
        editingToken = false
    }
    if (editingToken || settings.token.isEmpty()) {
        val tokenError = HomeAssistantServer.tokenProblem(token)?.takeIf { token.isNotBlank() }?.text()
        CtTextField(token, { if (it.length <= HomeAssistantServer.MaxToken) token = it }, stringResource(R.string.ha_token),
            error = tokenError, mono = true, placeholder = stringResource(R.string.ha_token_placeholder),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { saveToken(); focus.clearFocus() }),
            trailing = if (settings.token.isEmpty()) null else ({
                CtIconButton(CockpitIcon.Close, stringResource(R.string.ha_keep_token), { token = ""; editingToken = false })
            }))
    } else {
        CtStateBox(CockpitIcon.Lock, stringResource(R.string.ha_token_saved)) {
            CtIconButton(CockpitIcon.Edit, stringResource(R.string.ha_replace_token), { editingToken = true })
            CtIconButton(CockpitIcon.Trash, stringResource(R.string.ha_remove_token), { connection.setToken(""); editingToken = true })
        }
    }
    // Saves what was typed (address and a new token) and connects again.
    CtButton(stringResource(R.string.action_test), {
        saveAddress()
        saveToken()
        focus.clearFocus()
        attempt++
    }, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill,
        enabled = HomeAssistantServer.addressProblem(address) == null && (typedTokenValid || settings.token.isNotEmpty()))

    CtSectionHeader(stringResource(R.string.ha_connection))
    LaunchedEffect(settings, attempt) {
        if (!settings.configured) { check = Check.Idle; return@LaunchedEffect }
        check = Check.Running
        delay(300)
        check = try { client.check(settings); Check.Connected }
            catch (error: HomeAssistantFailure) { Check.Failed(error.problem) }
    }
    when (val state = check) {
        Check.Idle -> CtStateBox(CockpitIcon.Home, stringResource(R.string.not_set_up), tone = CtStateTone.Stale)
        Check.Running -> CtStateBox(CockpitIcon.Time, stringResource(R.string.connecting), tone = CtStateTone.Stale)
        Check.Connected -> CtStateBox(CockpitIcon.Check, stringResource(R.string.connected))
        is Check.Failed -> CtErrorBox(state.problem.text(), stringResource(R.string.action_retry), { attempt++ })
    }
}

private sealed interface Load {
    data object Loading : Load
    data class Loaded(val entities: List<HomeAssistantEntity>) : Load
    data class Failed(val problem: ds.cooltool.metrics.Problem) : Load
}

/**
 * The entity chooser: every entity of the server, searched by name, ID and attribute name. Tapping an entity reads its state; its attributes hang below it
 * as a tree and each one can be tapped to read that attribute instead.
 */
@Composable
internal fun HomeAssistantPicker(
    client: HomeAssistantClient,
    configured: Boolean,
    selected: HomeAssistantEntityRef?,
    openSetup: () -> Unit,
    /** The chosen entity and, when still listed, the entity chosen before it. */
    pick: (HomeAssistantEntityRef, HomeAssistantEntity, previous: HomeAssistantEntity?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var load by remember { mutableStateOf<Load>(Load.Loading) }
    var attempt by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    // Per entity: true shows every attribute, false none; absent shows the ones the search matched.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(configured, attempt) {
        if (!configured) return@LaunchedEffect
        load = Load.Loading
        load = try { Load.Loaded(client.states()) }
            catch (error: CancellationException) { throw error }
            catch (error: HomeAssistantFailure) { Load.Failed(error.problem) }
    }
    val pad = SettingsGeometry.pagePadding
    Column(modifier.fillMaxSize()) {
        if (!configured) {
            Column(Modifier.padding(horizontal = pad, vertical = 12.dp)) {
                CtStateBox(CockpitIcon.Home, stringResource(R.string.ha_not_set_up), tone = CtStateTone.Stale) {
                    CtButton(stringResource(R.string.action_set_up), openSetup, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
                }
            }
            return
        }
        CtTextField(query, { if (it.length <= 80) query = it }, stringResource(R.string.search), Modifier.padding(start = pad, end = pad, top = 8.dp),
            placeholder = stringResource(R.string.ha_search_placeholder),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
        when (val state = load) {
            Load.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CtLoading() }
            is Load.Failed -> Column(Modifier.padding(horizontal = pad, vertical = 12.dp)) {
                CtErrorBox(state.problem.text(), stringResource(R.string.action_retry), { attempt++ })
            }
            is Load.Loaded -> {
                val matches = remember(state.entities, query) { state.entities.search(query) }
                val previous = state.entities.firstOrNull { it.entityId == selected?.entityId }
                if (matches.isEmpty()) Column(Modifier.padding(horizontal = pad, vertical = 12.dp)) {
                    CtStateBox(CockpitIcon.Search, stringResource(R.string.ha_no_entities), tone = CtStateTone.Stale)
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + 16.dp)) {
                    items(matches, key = { it.entity.entityId }) { match ->
                        val entity = match.entity
                        val open = expanded[entity.entityId]
                        val shown = when (open) {
                            true -> entity.attributes
                            false -> emptyList()
                            null -> match.matchedAttributes
                        }
                        Column {
                            EntityRow(entity, selected?.entityId == entity.entityId && selected.attribute == null,
                                attributesShown = shown.size == entity.attributes.size && shown.isNotEmpty(),
                                toggle = if (entity.attributes.isEmpty()) null else ({
                                    expanded[entity.entityId] = !(shown.size == entity.attributes.size)
                                }),
                                pick = { pick(HomeAssistantEntityRef(entity.entityId), entity, previous) })
                            shown.forEachIndexed { index, attribute ->
                                AttributeRow(attribute.name, attribute.text, index == shown.lastIndex,
                                    selected?.entityId == entity.entityId && selected.attribute == attribute.name) {
                                    pick(HomeAssistantEntityRef(entity.entityId, attribute.name), entity, previous)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An entity's line: friendly name over its ID, its state at the right and an expander for attributes. */
@Composable
private fun EntityRow(
    entity: HomeAssistantEntity, selected: Boolean, attributesShown: Boolean,
    toggle: (() -> Unit)?, pick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = pick)
            .padding(start = SettingsGeometry.pagePadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EntityText(entity.name, entity.entityId, stateText(entity), selected, Modifier.weight(1f).padding(vertical = 8.dp))
        if (toggle != null) CtIconButton(CockpitIcon.Chevron,
            stringResource(if (attributesShown) R.string.ha_hide_attributes else R.string.ha_show_attributes, entity.name), toggle,
            Modifier.rotate(if (attributesShown) 180f else 0f))
        // Values line up whether or not the row has an expander.
        else Spacer(Modifier.width(48.dp))
    }
}

/** The name and ID of an entity, its value to the right; shared by the chooser and the sensor page. */
@Composable
internal fun EntityText(name: String, entityId: String, value: String?, selected: Boolean, modifier: Modifier = Modifier) {
    val c = Cockpit.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CtText(name, Cockpit.type.body, color = if (selected) c.accent else c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            CtText(entityId, Cockpit.type.dataSmall, color = c.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) CtText(value, Cockpit.type.data, Modifier.padding(start = 4.dp),
            color = if (selected) c.accent else c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One attribute hanging off its entity: a tree branch, the attribute's name and value. */
@Composable
internal fun AttributeRow(name: String, value: String?, last: Boolean, selected: Boolean, pick: (() -> Unit)?) {
    val c = Cockpit.colors
    val line = c.lineStrong
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (pick != null) Modifier.clickable(role = Role.Button, onClick = pick) else Modifier)
            .padding(start = SettingsGeometry.pagePadding + 8.dp, end = SettingsGeometry.pagePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ├ or └: the branch from the entity above to this attribute.
        Box(Modifier.width(24.dp).fillMaxHeight().heightIn(min = 48.dp).drawBehind {
            val x = 4.dp.toPx()
            val stroke = 1.dp.toPx()
            drawLine(line, Offset(x, 0f), Offset(x, if (last) size.height / 2 else size.height), stroke)
            drawLine(line, Offset(x, size.height / 2), Offset(size.width - 4.dp.toPx(), size.height / 2), stroke)
        })
        CtText(name, Cockpit.type.secondary, Modifier.weight(1f).padding(start = 4.dp),
            color = if (selected) c.accent else c.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // A long value never squeezes the attribute's name.
        if (value != null) CtText(value, Cockpit.type.data, Modifier.padding(start = 12.dp).widthIn(max = 160.dp),
            color = if (selected) c.accent else c.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A state with its unit, as the server words it. */
internal fun stateText(entity: HomeAssistantEntity) =
    if (entity.unit != null && entity.state.toDoubleOrNull() != null) "${entity.state} ${entity.unit}" else entity.state

/**
 * The sensor page's Home Assistant source: the chosen entity, and the chosen attribute below it as one
 * branch, with the current value; tapping the box opens the chooser.
 */
@Composable
internal fun HomeAssistantSourceBox(location: String, editable: Boolean, metric: PanelMetric) {
    val ui = LocalHomeAssistant.current ?: return
    val ref = HomeAssistantEntityRef.parse(location)
    if (!ui.configured) {
        CtStateBox(CockpitIcon.Home, stringResource(R.string.ha_not_set_up), tone = CtStateTone.Stale) {
            CtButton(stringResource(R.string.action_set_up), ui.openSetup, style = CtButtonStyle.Borderless, shape = CtButtonShape.Pill)
        }
        return
    }
    if (ref == null) {
        CtStateBox(CockpitIcon.Home, stringResource(R.string.ha_choose_entity),
            onClick = if (editable) ({ ui.openPicker(metric) }) else null)
        return
    }
    var entity by remember(ref.entityId) { mutableStateOf<HomeAssistantEntity?>(null) }
    LaunchedEffect(ref.entityId) {
        entity = try { ui.entity(ref.entityId) } catch (_: HomeAssistantFailure) { null }
    }
    val current = entity
    val shape = Cockpit.shapes.regular
    Column(Modifier.fillMaxWidth().well(shape, ring = Cockpit.colors.line).clip(shape)
        .clickable(enabled = editable, onClickLabel = stringResource(R.string.ha_choose_another), role = Role.Button) { ui.openPicker(metric) }
        .padding(vertical = 4.dp)) {
        Row(Modifier.padding(start = SettingsGeometry.pagePadding - 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EntityText(current?.name ?: ref.entityId, ref.entityId,
                if (ref.attribute == null) current?.let(::stateText) else null, false, Modifier.weight(1f).padding(vertical = 8.dp))
            if (editable) CtIcon(CockpitIcon.Chevron, null, Modifier.rotate(-90f), size = 20.dp, tint = Cockpit.colors.fg3)
        }
        ref.attribute?.let { name -> AttributeRow(name, current?.attribute(name)?.text, last = true, selected = false, pick = null) }
    }
}
