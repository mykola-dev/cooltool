package ds.cooltool.metrics

/** Session-local high-water mark. Never persist a reading-dependent width in a profile. */
fun expandedPanelWidth(minimum: Int, natural: Int, previous: Int, available: Int): Int {
    require(minimum >= 0 && natural >= 0 && previous >= 0 && available >= 0)
    return maxOf(minimum, natural, previous).coerceAtMost(available)
}

/** Same minimum-vs-content rule as width; height does not retain a session high-water mark. */
fun minimumPanelHeight(minimum: Int, natural: Int, available: Int): Int {
    require(minimum >= 0 && natural >= 0 && available >= 0)
    return maxOf(minimum, natural).coerceAtMost(available)
}

/** Explicit dimensions take precedence; Auto measures content, with a bounded empty fallback. */
fun panelDimension(custom: Int, natural: Int, fallback: Int, available: Int): Int =
    (if (custom > 0) custom else maxOf(natural, fallback)).coerceIn(0, available)
