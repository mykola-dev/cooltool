package ds.cooltool

import org.junit.Assert.*
import org.junit.Test

class SamplingInputTest {
    @Test fun onlyFiniteInRangeValuesAreSaved() {
        assertEquals(250L, parseIntervalSeconds("0.25"))
        assertEquals(1_250L, parseIntervalSeconds("1.25"))
        assertEquals(600_000L, parseIntervalSeconds("600"))
        listOf("", ".", "-", "0", "0.249", "600.001", "3600", "86400", "NaN", "Infinity", "abc").forEach {
            assertNull(parseIntervalSeconds(it))
        }
    }
}
