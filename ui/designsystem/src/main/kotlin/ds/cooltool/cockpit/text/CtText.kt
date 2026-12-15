package ds.cooltool.cockpit.text

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ds.cooltool.cockpit.theme.CtTextStyle
import java.util.Locale

/**
 * Text in a Cockpit style. Caps styles are uppercased for display only;
 * accessibility keeps the original wording. Never pass user content
 * (profile or sensor names) in a caps style.
 */
@Composable
fun CtText(
    text: String,
    style: CtTextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
) {
    val shown = if (style.caps) text.uppercase(Locale.getDefault()) else text
    val semantics = if (style.caps) Modifier.semantics { contentDescription = text } else Modifier
    Text(
        shown, modifier.then(semantics),
        color = if (color != Color.Unspecified) color else LocalContentColor.current,
        style = style.style, maxLines = maxLines, overflow = overflow, textAlign = textAlign,
    )
}
