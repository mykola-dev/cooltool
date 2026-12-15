package ds.cooltool.panel

import androidx.compose.ui.text.font.FontFamily
import ds.cooltool.fonts.BundledFont
import ds.cooltool.metrics.PanelFont

/** Explicit mapping keeps persisted identities independent of font resource names. */
fun PanelFont.family(): FontFamily = when (this) {
    PanelFont.System -> FontFamily.Default
    PanelFont.ChakraPetch -> BundledFont.ChakraPetch.family
    PanelFont.ShareTechMono -> BundledFont.ShareTechMono.family
    PanelFont.Exo2 -> BundledFont.Exo2.family
    PanelFont.JetBrainsMono -> BundledFont.JetBrainsMono.family
    PanelFont.Oxanium -> BundledFont.Oxanium.family
    PanelFont.Rajdhani -> BundledFont.Rajdhani.family
}
