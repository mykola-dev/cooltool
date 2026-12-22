package ds.cooltool.custom

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import ds.cooltool.metrics.PanelMetric

/**
 * Shared by a custom sensor's page and the top bar's Reset: the sensor whose fields hold an edit
 * that is not saved yet (an invalid field), and a counter Reset bumps so those fields reload.
 */
internal class CustomEditSession {
    var pending by mutableStateOf<PanelMetric?>(null)
    var resets by mutableIntStateOf(0)
}

internal val LocalCustomEdits = staticCompositionLocalOf { CustomEditSession() }

/** The scroll state of the open settings page, for controls that keep themselves in place while content above changes. */
internal val LocalSettingsScroll = staticCompositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** False in a tab composed ahead of time but not shown yet: it must not start one-shot source reads. */
internal val LocalSettingsPageShown = compositionLocalOf { true }
