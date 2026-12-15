package ds.cooltool.fonts

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/**
 * Locally bundled SIL OFL 1.1 font families (see `ui/fonts/README.md`).
 * No downloadable-fonts provider and no network access.
 */
enum class BundledFont(val title: String) {
    ChakraPetch("Chakra Petch"),
    ShareTechMono("Share Tech Mono"),
    Exo2("Exo 2"),
    JetBrainsMono("JetBrains Mono"),
    Oxanium("Oxanium"),
    Rajdhani("Rajdhani");

    val family: FontFamily by lazy { familyOf(this) }
}

@OptIn(ExperimentalTextApi::class)
private fun variable(resId: Int, vararg weights: Int): FontFamily = FontFamily(
    weights.map { weight ->
        Font(resId, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

private fun familyOf(font: BundledFont): FontFamily = when (font) {
    BundledFont.ChakraPetch -> FontFamily(
        Font(R.font.chakra_petch_regular, FontWeight.Normal),
        Font(R.font.chakra_petch_medium, FontWeight.Medium),
        Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
        Font(R.font.chakra_petch_bold, FontWeight.Bold),
    )
    // Single weight: never request synthetic bold for data text.
    BundledFont.ShareTechMono -> FontFamily(Font(R.font.share_tech_mono_regular, FontWeight.Normal))
    BundledFont.Exo2 -> variable(R.font.exo2_variable, 400, 500, 600, 700)
    BundledFont.JetBrainsMono -> variable(R.font.jetbrains_mono_variable, 400, 500, 600)
    BundledFont.Oxanium -> variable(R.font.oxanium_variable, 400, 500, 600, 700)
    BundledFont.Rajdhani -> FontFamily(
        Font(R.font.rajdhani_medium, FontWeight.Medium),
        Font(R.font.rajdhani_semibold, FontWeight.SemiBold),
        Font(R.font.rajdhani_bold, FontWeight.Bold),
    )
}
