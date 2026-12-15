package ds.cooltool.metrics

enum class MemoryMethod(
    override val id: String, override val title: String, override val scope: String,
) : MeasurementMethod {
    Android("android_memoryinfo", "Android available memory",
        "System ActivityManager.MemoryInfo: available RAM including reclaimable memory; used = total − available. The legacy app's alternative mode."),
    FreeCached("proc_free_cached", "Free + cached (legacy estimate)",
        "System /proc/meminfo: MemFree + Cached; used = MemTotal − (MemFree + Cached). Not MemAvailable: excludes buffers and does not model all reclaimable memory. OEM access may be restricted."),
}

val memoryMetrics = setOf(PanelMetric.MemoryAvailable, PanelMetric.MemoryTotal)

/** Legacy formula, repaired to use named fields rather than line offsets. Linux kB means KiB. */
fun parseFreeCachedMemory(text: String): MemoryFrame? {
    if (text.length > 65_536) return null
    val fields = mutableMapOf<String, Long>()
    val required = setOf("MemTotal", "MemFree", "Cached")
    for (line in text.lineSequence()) {
        val key = line.substringBefore(':')
        if (key !in required) continue
        val parts = line.substringAfter(':', "").trim().split(Regex("\\s+"))
        if (key in fields || parts.size != 2 || parts[1] != "kB") return null
        val kib = parts[0].toLongOrNull()?.takeIf { it >= 0 && it <= Long.MAX_VALUE / 1024 } ?: return null
        fields[key] = kib * 1024
    }
    val total = fields["MemTotal"]?.takeIf { it > 0 } ?: return null
    val free = fields["MemFree"] ?: return null
    val cached = fields["Cached"] ?: return null
    if (free > total || cached > total - free) return null
    return MemoryFrame(free + cached, total)
}
