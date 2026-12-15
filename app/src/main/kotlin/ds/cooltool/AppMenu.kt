package ds.cooltool

import ds.cooltool.cockpit.theme.remoteScrollArea
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.cockpit.component.CtDivider
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.component.CtMenu
import ds.cooltool.cockpit.component.CtMenuItem
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException

internal const val RepositoryUrl = "https://github.com/mykola-dev/cooltool"
internal const val IssuesUrl = "$RepositoryUrl/issues"

/** Top-bar overflow (mockup ⋮ menu): GitHub, Donate (crypto addresses), Check for updates (release builds) and About. */
@Composable
internal fun AppOverflowMenu(enabled: Boolean = true, checkForUpdates: (() -> Unit)? = null) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    var donate by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Box {
        CtIconButton(CockpitIcon.More, stringResource(R.string.menu_more), { expanded = true }, enabled = enabled)
        CtMenu(expanded, { expanded = false }) {
            CtMenuItem("GitHub", { expanded = false; uri.openUriSafely(RepositoryUrl) }, CockpitIcon.Code)
            CtMenuItem(stringResource(R.string.menu_donate), { expanded = false; donate = true }, CockpitIcon.Heart)
            if (checkForUpdates != null) CtMenuItem(stringResource(R.string.menu_check_updates),
                { expanded = false; checkForUpdates() }, CockpitIcon.Download)
            CtMenuItem(stringResource(R.string.menu_about), { expanded = false; about = true }, CockpitIcon.Info)
        }
    }
    if (about) AboutDialog { about = false }
    if (donate) DonateDialog { donate = false }
}

private fun androidx.compose.ui.platform.UriHandler.openUriSafely(url: String) {
    // No browser installed is not a crash.
    try { openUri(url) } catch (_: IllegalArgumentException) { } catch (_: android.content.ActivityNotFoundException) { }
}

/** About + changelog, after the legacy first-run dialog (no e-mail; issues go to GitHub). */
@Composable
internal fun AboutDialog(dismiss: () -> Unit) {
    val c = Cockpit.colors
    val type = Cockpit.type
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val releases by produceState(emptyList(), context) {
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open(ChangelogAsset).bufferedReader().use { parseChangelog(it.readText()) }
            } catch (e: IOException) {
                Timber.w(e, "Failed to read changelog asset")
                emptyList()
            }
        }
    }
    val name = stringResource(R.string.toolbar_brand_name)
    val generation = stringResource(R.string.toolbar_brand_version)
    CtDialog(
        dismiss, stringResource(R.string.about_title, name, generation),
        actions = { CtButton(stringResource(R.string.action_ok), dismiss, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill) },
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // The top bar's brand: the name with the generation as accent data text on its baseline.
                Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$name $generation" }) {
                    CtText(name, type.brand, Modifier.alignByBaseline(), maxLines = 1)
                    CtText(generation, type.data, Modifier.alignByBaseline().padding(start = 8.dp), color = c.accent, maxLines = 1)
                }
                CtText(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), type.data, color = c.fg3)
            }
        },
    ) {
        val scroll = rememberScrollState()
        Column(
            // Shrinks to the window (TV height), keeping the title and OK on screen.
            Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)
                .remoteScrollArea(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CtText(
                stringResource(R.string.about_summary, name),
                type.body,
            )
            CtText(stringResource(R.string.about_issues_prompt), type.secondary, color = c.fg2)
            CtButton(stringResource(R.string.about_issues), { uri.openUriSafely(IssuesUrl) }, style = CtButtonStyle.Outline,
                shape = CtButtonShape.Pill, icon = CockpitIcon.Code)
            CtDivider()
            CtText(stringResource(R.string.about_whats_new), type.fieldLabel, color = c.fg2)
            releases.forEach { release ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CtText(release.version, type.data, color = c.accent)
                    CtText(release.notes, type.secondary, color = c.fg2)
                }
            }
            CtDivider()
            CtText(stringResource(R.string.about_since), type.secondary, Modifier.fillMaxWidth(), color = c.fg3,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

private const val ChangelogAsset = "CHANGELOG.md"

internal data class ChangelogRelease(val version: String, val notes: String)

/** Parses `CHANGELOG.md` sections (`## <version>`) in file order (newest first). */
internal fun parseChangelog(markdown: String): List<ChangelogRelease> {
    val releases = mutableListOf<ChangelogRelease>()
    var currentVersion: String? = null
    val currentNotes = mutableListOf<String>()
    fun flush() {
        val version = currentVersion ?: return
        if (currentNotes.isNotEmpty()) {
            releases += ChangelogRelease(version, currentNotes.joinToString("\n"))
        }
        currentNotes.clear()
    }
    markdown.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        when {
            line.startsWith("## ") -> {
                flush()
                currentVersion = line.removePrefix("## ").trim()
            }
            line.startsWith("# ") || line.isEmpty() -> Unit
            currentVersion != null -> currentNotes += line
        }
    }
    flush()
    return releases
}

