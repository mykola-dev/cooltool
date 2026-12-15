package ds.cooltool.metrics

import java.math.BigInteger

/** Increment a trailing decimal index, skipping occupied names within the 80-character limit. */
fun nextProfileName(name: String, existing: Collection<String>): String {
    val base = name.dropLastWhile { it in '0'..'9' }
    val digits = name.substring(base.length)
    var number = if (digits.isEmpty()) BigInteger.valueOf(2) else BigInteger(digits) + BigInteger.ONE
    while (true) {
        val suffix = number.toString()
        require(suffix.length <= 80)
        val candidate = base.take(80 - suffix.length).trimEnd() + suffix
        if (existing.none { it.equals(candidate, ignoreCase = true) }) return candidate
        number += BigInteger.ONE
    }
}
