package ds.cooltool.metrics

import java.util.UUID

/**
 * App settings outside profiles that a backup carries. Device-bound state never does: the Home
 * Assistant token, Shell Link pairing keys and session, the Hide status bar system state, the data
 * usage start time, panel session state and granted access.
 */
data class AppSettings(
    /** Storage keys of predefined sensors in the user's Sensors list order; empty is catalog order. */
    val sensorOrder: List<String> = emptyList(),
    /** The color chooser's saved swatches (ARGB). */
    val swatches: List<Long> = emptyList(),
    val hideCoolToolNotifications: Boolean = false,
    val runOnStartup: Boolean = false,
    val shellLinkAutoReconnect: Boolean = true,
    val homeAssistantAddress: String = "",
    /** Collapsible settings sections by key: open or folded. */
    val sections: Map<String, Boolean> = emptyMap(),
) {
    init {
        require(sensorOrder.size <= MaxEntries && sensorOrder.all { it.matches(KeyPattern) } &&
            sensorOrder.distinct().size == sensorOrder.size) { "Invalid sensor order." }
        require(swatches.size <= MaxSwatches && swatches.all { it in 0..0xFFFFFFFFL }) { "Invalid swatches." }
        require(homeAssistantAddress.length <= 1024 && homeAssistantAddress.none { it.isISOControl() })
        require(sections.size <= MaxEntries && sections.keys.all { it.matches(SectionPattern) }) { "Invalid section keys." }
    }

    companion object {
        const val MaxSwatches = 64
        const val MaxEntries = 512
        private val KeyPattern = Regex("[a-z][a-z0-9_]{0,79}")
        private val SectionPattern = Regex("[A-Za-z0-9_.:-]{1,120}")
    }
}

/** A decoded backup: profiles in list order (sharing one library), the active one and app settings. */
data class Backup(val profiles: List<ProfileCodec.Import>, val activeIndex: Int, val settings: AppSettings) {
    init {
        require(profiles.isNotEmpty() && activeIndex in profiles.indices)
    }

    val customSensorCount: Int get() = profiles.first().content.appearance.registry.customSensors.size

    /** The profiles with fresh IDs; names are unique as in the backup's list. */
    fun collection(newId: () -> String = { UUID.randomUUID().toString() }): ProfileCollection {
        val profiles = profiles.map { PanelProfile(newId(), it.name, content = it.content) }
        return ProfileCollection(profiles[activeIndex].id, profiles)
    }
}
