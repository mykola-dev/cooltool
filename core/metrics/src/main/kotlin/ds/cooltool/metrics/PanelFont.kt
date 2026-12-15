package ds.cooltool.metrics

/** Portable font identities; no Android or settings-theme dependency. */
enum class PanelFont(val storageKey: String, val title: String) {
    System("system", "System default"),
    ChakraPetch("chakra_petch", "Chakra Petch"),
    ShareTechMono("share_tech_mono", "Share Tech Mono"),
    Exo2("exo_2", "Exo 2"),
    JetBrainsMono("jetbrains_mono", "JetBrains Mono"),
    Oxanium("oxanium", "Oxanium"),
    Rajdhani("rajdhani", "Rajdhani");

    companion object {
        fun fromStorageKey(key: String): PanelFont =
            requireNotNull(entries.firstOrNull { it.storageKey == key }) { "Unknown panel font." }
    }
}
