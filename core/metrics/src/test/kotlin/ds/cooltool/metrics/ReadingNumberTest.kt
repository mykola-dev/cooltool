package ds.cooltool.metrics

import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingNumberTest {
    @Test fun matchesFreshFormattersAcrossLocaleAndPrecisionChanges() {
        for (locale in listOf(Locale.US, Locale.FRANCE, Locale.forLanguageTag("ar-EG"), Locale.US)) {
            for (digits in listOf(null, 0, 6, 1, 2, 3, 4, 5, 0, null)) {
                val reference = NumberFormat.getNumberInstance(locale)
                if (digits != null) reference.maximumFractionDigits = digits
                for (value in listOf(-0.0, 0.0, -1234.5678912, 12.5, 123456789.125)) {
                    assertEquals(reference.format(value), formatReadingNumber(value, locale, digits))
                }
            }
        }
    }

    @Test fun concurrentReadersKeepTheirPrecision() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val readers = (0..6).map { digits ->
                pool.submit {
                    val reference = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = digits }
                    repeat(300) {
                        val value = it * 123.456789
                        assertEquals(reference.format(value), formatReadingNumber(value, Locale.US, digits))
                    }
                }
            }
            readers.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }
}
