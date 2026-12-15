package ds.cooltool.metrics

import java.text.NumberFormat
import java.util.Locale

// NumberFormat is mutable. Keep only the current locale on each rendering thread.
private class ReadingFormats(val locale: Locale) {
    val default = NumberFormat.getNumberInstance(locale)
    val precisions = arrayOfNulls<NumberFormat>(7) // Custom recipes allow 0..6 decimals.
}

private val readingFormats = ThreadLocal<ReadingFormats>()

fun formatReadingNumber(value: Double, locale: Locale, decimals: Int? = null): String {
    val formats = readingFormats.get()?.takeIf { it.locale == locale }
        ?: ReadingFormats(locale).also(readingFormats::set)
    if (decimals == null) return formats.default.format(value)
    val format = formats.precisions.getOrNull(decimals) ?: NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = decimals
        if (decimals in formats.precisions.indices) formats.precisions[decimals] = this
    }
    return format.format(value)
}
