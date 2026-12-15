package ds.cooltool.metrics

fun defaultGaugeColor(metric: PanelMetric): Int {
    // Preserve existing built-in colors; custom identity, not ordering, selects its palette.
    val index = PanelMetric.entries.indexOf(metric).takeIf { it >= 0 } ?: (metric.storageKey.hashCode() and Int.MAX_VALUE)
    return listOf(0x58C4F6, 0x9BE15D, 0xFFCD57, 0xFF8F70, 0xBF9BFA, 0x66D9CE)[index % 6]
}
