package ds.cooltool.metrics

/**
 * The ready-made profiles a fresh install starts with: Cool Tool (active), Classic, Slim Bar, Eq,
 * Bottom Gauges, FOMO, Temperatures and Shitload, sharing the preset custom sensor library.
 * In each, only the sensors placed on its panel are switched on.
 *
 * The bundled document is in the current local schema; a schema bump must regenerate it
 * (DefaultProfilesTest fails otherwise).
 */
object DefaultProfiles {
    private const val Resource = "/ds/cooltool/metrics/default-profiles.json"

    fun load(): ProfileCollection {
        val text = checkNotNull(DefaultProfiles::class.java.getResourceAsStream(Resource)) { "Missing $Resource" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        return ProfileCodec.decodeCollection(text)
    }
}
