package ds.cooltool.metrics

/**
 * Text sensors with a fixed set of values. Each value can be shown as the user's own text,
 * one field per value; no patterns are involved.
 */
object TextStates {
    const val MaxLength = 32

    /** The values [metric] reports, in the order the editor lists them; null for free text. */
    fun of(metric: PanelMetric): List<String>? = when (metric) {
        PanelMetric.BatteryStatus -> listOf("Charging", "Discharging", "Full", "Not charging")
        PanelMetric.BatteryPlugged -> listOf("Unplugged", "AC", "USB", "Wireless", "Dock")
        PanelMetric.NetworkTransport ->
            listOf("Wi-Fi", "Cellular", "Ethernet", "VPN", "Bluetooth", "Other transport", "No default network")
        else -> null
    }

    /** Several transports of one network are reported together ("VPN + Wi-Fi"); each part is renamed. */
    private const val Separator = " + "

    fun problem(text: String): Problem? = when {
        text.isBlank() -> ProblemKind.EnterText()
        text.length > MaxLength -> ProblemKind.UpToCharacters(MaxLength)
        else -> null
    }

    fun isValid(metric: PanelMetric, names: Map<String, String>): Boolean {
        val states = of(metric) ?: return false
        return names.isNotEmpty() && names.all { (state, text) -> state in states && problem(text) == null && text != state }
    }

    /**
     * [value] with each known state renamed; a state the user did not rename shows as [default]
     * makes it (the app's own word for it), and unknown text passes through [default] unchanged.
     */
    fun rename(metric: PanelMetric, value: String, names: Map<String, String>, default: (String) -> String = { it }): String {
        names[value]?.let { return it }
        if (metric != PanelMetric.NetworkTransport || Separator !in value) return default(value)
        return value.split(Separator).joinToString(Separator) { names[it] ?: default(it) }
    }
}
