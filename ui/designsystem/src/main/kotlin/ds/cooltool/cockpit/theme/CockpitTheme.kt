package ds.cooltool.cockpit.theme

import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalCockpitColors = staticCompositionLocalOf { CockpitColors() }
val LocalCockpitTypography = staticCompositionLocalOf<CockpitTypography> { error("CockpitTheme is missing") }
val LocalCockpitMotion = staticCompositionLocalOf { CockpitMotion(reduced = false) }

/** Token access for Cockpit components: `Cockpit.colors.accent`, `Cockpit.type.body`, … */
object Cockpit {
    val colors: CockpitColors @Composable @ReadOnlyComposable get() = LocalCockpitColors.current
    val type: CockpitTypography @Composable @ReadOnlyComposable get() = LocalCockpitTypography.current
    val motion: CockpitMotion @Composable @ReadOnlyComposable get() = LocalCockpitMotion.current
    val space get() = CockpitSpacing
    val sizes get() = CockpitSizes
    val shapes get() = CockpitShapes
}

/** True when the system animator scale is zero ("Remove animations"). */
@Composable
fun systemAnimationsRemoved(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * Cockpit HUD theme. Also bridges the tokens into Material 3 so any remaining
 * Material component (progress, text selection) looks coherent during migration.
 */
@Composable
fun CockpitTheme(content: @Composable () -> Unit) {
    val colors = remember { CockpitColors() }
    val type = remember { CockpitTypography.cockpit() }
    val motion = CockpitMotion(reduced = systemAnimationsRemoved())
    val material = remember(type) {
        val base = Typography()
        fun m(t: CtTextStyle) = t.style
        Typography(
            displayLarge = base.displayLarge.merge(m(type.display)).copy(fontSize = base.displayLarge.fontSize),
            displayMedium = base.displayMedium.merge(m(type.display)).copy(fontSize = base.displayMedium.fontSize),
            displaySmall = m(type.display),
            headlineLarge = m(type.display),
            headlineMedium = m(type.brand),
            headlineSmall = m(type.title),
            titleLarge = m(type.title),
            titleMedium = m(type.bodyStrong),
            titleSmall = m(type.label),
            bodyLarge = m(type.body),
            bodyMedium = m(type.secondary),
            bodySmall = m(type.caption),
            labelLarge = m(type.label),
            labelMedium = m(type.caption),
            labelSmall = m(type.nav),
        )
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft, onPrimaryContainer = colors.accent,
            secondary = colors.accent, onSecondary = colors.onAccent,
            secondaryContainer = colors.surface3, onSecondaryContainer = colors.fg,
            background = colors.bg, onBackground = colors.fg,
            surface = colors.bg, onSurface = colors.fg,
            surfaceVariant = colors.surface2, onSurfaceVariant = colors.fg2,
            surfaceContainer = colors.surface2, surfaceContainerHigh = colors.surface3,
            surfaceContainerHighest = colors.surface3, surfaceContainerLow = colors.surface,
            inverseOnSurface = colors.bg, inverseSurface = colors.fg,
            outline = colors.lineStrong, outlineVariant = colors.line,
            error = colors.critical, onError = colors.bg,
        ),
        typography = material,
        shapes = Shapes(
            extraSmall = CockpitShapes.small, small = CockpitShapes.regular,
            medium = CockpitShapes.regular, large = CockpitShapes.large, extraLarge = CockpitShapes.large,
        ),
    ) {
        CompositionLocalProvider(
            LocalCockpitColors provides colors,
            LocalCockpitTypography provides type,
            LocalCockpitMotion provides motion,
            LocalContentColor provides colors.fg,
            // The standard, subtle Android ripple (maintainer request), tinted by content color.
            LocalIndication provides ControllerIndication(androidx.compose.material3.ripple(), colors.accent),
            LocalTextSelectionColors provides remember(colors) {
                TextSelectionColors(handleColor = colors.accent, backgroundColor = colors.accent.copy(alpha = .3f))
            },
            // On TV, Compose otherwise pivots every focused item to 30 % of the viewport, so
            // each move scrolls the page; keep the phone's scroll-only-when-needed behavior.
            @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalBringIntoView,
            content = content,
        )
    }
}

/** Compose's own default: scroll only as far as needed to show the requested bounds. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val MinimalBringIntoView = object : androidx.compose.foundation.gestures.BringIntoViewSpec {}
