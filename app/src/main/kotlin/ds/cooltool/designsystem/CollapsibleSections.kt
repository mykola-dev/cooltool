package ds.cooltool.designsystem

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.theme.CockpitMotion
import kotlinx.coroutines.delay
import ds.cooltool.cockpit.component.CtCollapsibleSection
import ds.cooltool.cockpit.component.CtCollapsibleSectionHeader

/**
 * Which collapsible settings sections are open. App UI state, not profile data: kept per
 * install in its own preferences so it survives process death. A backup carries it, a profile
 * export never does.
 */
internal object SectionStates {
    const val File = "collapsible_sections"
    private fun preferences(context: Context) = ds.cooltool.preferences.PreferenceFile.of(context, File)

    fun expanded(context: Context, key: String, default: Boolean) = preferences(context).boolean(key, default)

    fun save(context: Context, key: String, expanded: Boolean) = preferences(context).edit { put(key, expanded) }

    fun all(context: Context): Map<String, Boolean> = preferences(context).booleans()

    /** Exactly [states]: sections without a value fall back to their defaults. */
    fun replaceAll(context: Context, states: Map<String, Boolean>) = preferences(context).edit {
        clear()
        states.forEach { (key, expanded) -> put(key, expanded) }
    }
}

/**
 * A settings section whose header folds it away. [key] names its stored open state; it starts
 * [defaultExpanded] until the user toggles it once. Opening it scrolls the page smoothly until
 * the whole section shows; a section taller than the screen stops with its header at the top.
 */
@Composable
fun CollapsibleSettingsSection(key: String, title: String, defaultExpanded: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var expanded by remember(key) { mutableStateOf(SectionStates.expanded(context, key, defaultExpanded)) }
    val requester = remember { BringIntoViewRequester() }
    var headerTop by remember { mutableFloatStateOf(0f) }
    var headerWidth by remember { mutableFloatStateOf(0f) }
    var sectionBottom by remember { mutableFloatStateOf(0f) }
    var opened by remember { mutableIntStateOf(0) }
    // Room below the end, so it clears the bottom bar and gesture area.
    val margin = with(LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(opened) {
        if (opened == 0) return@LaunchedEffect
        // After the expand animation, when the section has its full height.
        delay(CockpitMotion.MEDIUM + 32L)
        // Taller than the viewport, the request aligns its start: the header goes to the top.
        requester.bringIntoView(Rect(0f, 0f, headerWidth, sectionBottom - headerTop + margin))
    }
    CtCollapsibleSectionHeader(title, expanded, {
        expanded = !expanded
        SectionStates.save(context, key, expanded)
        if (expanded) opened++
    }, Modifier.bringIntoViewRequester(requester).onGloballyPositioned {
        headerTop = it.positionInRoot().y
        headerWidth = it.size.width.toFloat()
    })
    CtCollapsibleSection(expanded, modifier = Modifier.onGloballyPositioned {
        sectionBottom = it.positionInRoot().y + it.size.height
    }, content = content)
}
