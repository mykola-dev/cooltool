package ds.cooltool.cockpit.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ds.cooltool.fonts.BundledFont

/** A text style plus the mockup's uppercase transform, applied to displayed text only. */
@Immutable
data class CtTextStyle(val style: TextStyle, val caps: Boolean = false)

private fun style(
    family: FontFamily, weight: Int, size: Int, line: Int,
    tracking: TextUnit = TextUnit.Unspecified, caps: Boolean = false,
) = CtTextStyle(
    TextStyle(
        fontFamily = family, fontWeight = FontWeight(weight), fontSize = size.sp,
        lineHeight = line.sp, letterSpacing = tracking,
    ),
    caps,
)

/** Type scale of the Cockpit direction: Chakra Petch for words, Share Tech Mono for data. */
@Immutable
data class CockpitTypography(
    val display: CtTextStyle,
    val brand: CtTextStyle,
    val title: CtTextStyle,
    val section: CtTextStyle,
    val body: CtTextStyle,
    val bodyStrong: CtTextStyle,
    val secondary: CtTextStyle,
    val label: CtTextStyle,
    val button: CtTextStyle,
    val tab: CtTextStyle,
    val nav: CtTextStyle,
    val caption: CtTextStyle,
    val fieldLabel: CtTextStyle,
    val chip: CtTextStyle,
    val cardTitle: CtTextStyle,
    val metric: CtTextStyle,
    val data: CtTextStyle,
    val dataSmall: CtTextStyle,
    val vernierValue: CtTextStyle,
) {
    companion object {
        fun cockpit(
            words: FontFamily = BundledFont.ChakraPetch.family,
            mono: FontFamily = BundledFont.ShareTechMono.family,
        ) = CockpitTypography(
            display = style(words, 700, 32, 40, .06.em),
            brand = style(words, 700, 24, 32, .06.em),
            title = style(words, 600, 22, 28, .06.em),
            section = style(words, 700, 13, 16, .16.em, caps = true),
            body = style(words, 400, 16, 24),
            bodyStrong = style(words, 600, 16, 24),
            secondary = style(words, 400, 14, 20),
            label = style(words, 600, 14, 20, .04.em),
            button = style(words, 600, 13, 20, .12.em, caps = true),
            tab = style(mono, 400, 13, 16, .10.em, caps = true),
            nav = style(words, 600, 11, 14, .06.em, caps = true),
            caption = style(words, 400, 12, 16),
            fieldLabel = style(words, 400, 12, 16, .08.em, caps = true),
            chip = style(words, 600, 11, 12, .08.em, caps = true),
            cardTitle = style(words, 600, 15, 20, .06.em, caps = true),
            metric = style(mono, 400, 28, 32),
            data = style(mono, 400, 13, 18),
            dataSmall = style(mono, 400, 11, 14, .04.em),
            vernierValue = style(mono, 400, 22, 28),
        )
    }
}
