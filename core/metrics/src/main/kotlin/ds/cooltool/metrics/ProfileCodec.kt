package ds.cooltool.metrics

import java.io.InputStream
import kotlinx.serialization.json.*

/** A profile document this app refuses, with the reason shown to the user. */
class ProfileDocumentException(val problem: Problem) : IllegalArgumentException(problem.english)

/**
 * The JSON form of profiles: the local document (every profile and the custom sensor library) and
 * the portable export (one profile and the library). Writes use [CurrentVersion]; schemas 38
 * through 45 are upgraded without changing profile identities or presentation. Exports carry custom source
 * bindings (a backup for the user's own devices); secrets kept outside profiles, such as the Home
 * Assistant token, never reach a document.
 */
object ProfileCodec {
    /** A chart lane's `source` for the equalizer; sensor IDs never take this form. */
    private const val EqualizerChartKey = "equalizer"
    const val MaxBytes = 256 * 1024
    /** The schema this build reads and writes. */
    const val CurrentVersion = 46
    /** A whole-app backup: every profile, the library and the app settings. */
    const val BackupMaxBytes = 4 * 1024 * 1024
    const val ProfileFormat = "cooltool.profile"
    const val BackupFormat = "cooltool.backup"
    private val json = Json { prettyPrint = true }
    data class Import(val name: String, val content: ProfileContent)

    /** Older schemas, upgraded step by step before normal strict decoding. */
    private fun upgrade(root: JsonObject): JsonObject =
        upgradeNetworkInterval(upgradeSensorColors(upgradeAudioLevel(upgradePanelOpacity(upgradeChartOpacity(
            upgradeChartSettings(upgradeCharts(upgradePresentation(root))))))))

    /**
     * Until schema 45 HTTP and Home Assistant sensors had no shared interval, only a fixed 60 s
     * default that Reset stored as their own value. Those now follow the new Network interval.
     */
    private fun upgradeNetworkInterval(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 45L) return root
        val kinds = setOf(CustomSourceKind.Http.name, CustomSourceKind.HomeAssistant.name)
        val network = root.array("customSensors").map { it.jsonObject }.filter {
            ((it["recipe"] as? JsonObject)?.get("sourceKind") as? JsonPrimitive)?.contentOrNull in kinds
        }.map { it.text("id") }.toSet()
        fun profile(profile: JsonObject) = JsonObject(profile + mapOf(
            "sampling" to JsonObject(profile.obj("sampling") + ("networkMillis" to JsonPrimitive(DefaultNetworkMillis))),
            "metrics" to JsonArray(profile.array("metrics").map { element ->
                val row = element.jsonObject
                if (row.text("id") in network && "millis" in row && row.number("millis") == DefaultNetworkMillis)
                    JsonObject(row - "millis" + ("refresh" to JsonNull)) else row
            }),
        ))
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(46)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /**
     * Until schema 44 a sensor got a random color when first placed. Sensors off the panel without
     * a color of their own now store their fixed starting color; placed ones keep their look.
     */
    private fun upgradeSensorColors(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 44L) return root
        val presets = root.array("customSensors").associate {
            val sensor = it.jsonObject
            PanelMetric.fromStorageKey(sensor.text("id")) to (sensor["preset"] as? JsonPrimitive)?.contentOrNull
        }
        fun profile(profile: JsonObject): JsonObject {
            val visual = profile.obj("appearance")
            val placed = profile.array("metrics").map { it.jsonObject }
                .filter { it.bool("label") || it.bool("gauge") }.map { it.text("id") }.toSet() +
                visual.array("charts").map { lane ->
                    lane.jsonObject.text("source").let { if (it == EqualizerChartKey) PanelMetric.Audio.storageKey else it }
                }
            val palette = visual["palette"]?.jsonObject ?: JsonObject(emptyMap())
            val colors = palette["sensors"]?.jsonObject.orEmpty()
            val added = (PanelMetric.entries + presets.keys).filter {
                it.storageKey !in placed && colors[it.storageKey]?.jsonObject?.containsKey("text") != true
            }.associate {
                it.storageKey to JsonObject(colors[it.storageKey]?.jsonObject.orEmpty() +
                    ("text" to JsonPrimitive(initialSensorArgb(it, presets[it]))))
            }
            return JsonObject(profile + ("appearance" to JsonObject(visual +
                ("palette" to JsonObject(palette + ("sensors" to JsonObject(colors + added)))))))
        }
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(45)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /**
     * Schema 43 stored Audio's scale and alerts in percent of full-scale amplitude, its default text
     * unit. They are now dBFS, the native unit; Percent text is the position in that scale.
     */
    private fun upgradeAudioLevel(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 43L) return root
        fun JsonObject.decibels(key: String): Double? = if (key !in this) null else amplitudeDbfs(finite(key) / 100).let {
            // Wheel detents were whole decibels; undo the conversion's rounding noise.
            if (kotlin.math.abs(it - Math.rint(it)) < 1e-6) Math.rint(it) else it
        }
        fun audio(row: JsonObject): JsonObject = JsonObject(buildMap {
            putAll(row - setOf("unit", "range", "alert"))
            if (row["unit"]?.jsonPrimitive?.content != "dbfs") put("unit", JsonPrimitive(DisplayUnit.Percent.key))
            (row["range"] as? JsonObject)?.let { range ->
                val minimum = range.decibels("min")
                val maximum = range.decibels("max")
                if (minimum != null && maximum != null && minimum < maximum)
                    put("range", JsonObject(mapOf("min" to JsonPrimitive(minimum), "max" to JsonPrimitive(maximum))))
            }
            (row["alert"] as? JsonObject)?.let { alert ->
                put("alert", JsonObject(listOf("below", "above").mapNotNull { key ->
                    alert.decibels(key)?.let { key to JsonPrimitive(it) }
                }.toMap()))
            }
        })
        fun profile(profile: JsonObject) = JsonObject(profile + ("metrics" to JsonArray(profile.array("metrics").map {
            val row = it.jsonObject
            if (row.text("id") == PanelMetric.Audio.storageKey) audio(row) else row
        })))
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(44)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /** Schema 42 had a whole-panel opacity; panels are now always drawn fully opaque. */
    private fun upgradePanelOpacity(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 42L) return root
        fun profile(profile: JsonObject) =
            JsonObject(profile + ("appearance" to JsonObject(profile.obj("appearance") - "opacityPercent")))
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(43)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /**
     * Schema 41 kept an ARGB chart color per lane and per remembered source. Lanes now draw in
     * their sensor's color, so only the alpha survives, as the source's opacity when it differs
     * from the new 60% global opacity.
     */
    private fun upgradeChartOpacity(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 41L) return root
        fun opacity(color: JsonElement?): Int? = color?.takeUnless { it == JsonNull }?.jsonPrimitive?.long?.let { argb ->
            Math.round((argb ushr 24) * 100 / 255.0).toInt().takeIf { it != DefaultChartOpacityPercent }
        }
        fun profile(profile: JsonObject): JsonObject {
            val visual = profile.obj("appearance")
            val rows = LinkedHashMap<String, JsonObject>()
            visual.array("chartSettings").forEach { element ->
                val row = element.jsonObject
                rows[row.text("source")] = JsonObject(buildMap {
                    putAll(row - "color")
                    opacity(row["color"])?.let { put("opacityPercent", JsonPrimitive(it)) }
                })
            }
            val lanes = visual.array("charts").map { element ->
                val lane = element.jsonObject
                // A lane's color wins over its remembered one, as it did when drawn.
                if ("color" in lane) {
                    val key = lane.text("source")
                    val row = (rows[key] ?: JsonObject(mapOf("source" to JsonPrimitive(key)))) - "opacityPercent"
                    rows[key] = JsonObject(row + listOfNotNull(opacity(lane["color"])?.let { "opacityPercent" to JsonPrimitive(it) }))
                }
                JsonObject(lane - "color")
            }
            val settings = rows.values.filter { it.keys != setOf("source") }
            return JsonObject(profile + ("appearance" to JsonObject(visual + mapOf("charts" to JsonArray(lanes),
                "chartSettings" to JsonArray(settings), "chartOpacityPercent" to JsonPrimitive(DefaultChartOpacityPercent)))))
        }
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(42)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /** Existing lanes retain their ARGB, including transparent colors, as remembered choices. */
    private fun upgradeChartSettings(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 40L) return root
        fun profile(profile: JsonObject): JsonObject {
            val visual = profile.obj("appearance")
            val rows = profile.array("metrics")
            val audio = buildJsonObject {
                put("id", "audio"); put("label", false); put("gauge", false); put("refresh", JsonNull)
                put("enabled", visual.array("charts").any { it.jsonObject.text("source") == EqualizerChartKey })
            }
            return JsonObject(profile + mapOf("metrics" to JsonArray(
                if (rows.any { it.jsonObject.text("id") == "audio" }) rows else rows + audio),
                "appearance" to JsonObject(visual + mapOf("chartSettings" to JsonArray(emptyList()),
                    "audioLevelMode" to JsonPrimitive("RMS"), "audioLevelDecayMillis" to JsonPrimitive(DefaultSpectrumDecayMillis)))))
        }
        return JsonObject(root.toMutableMap().also {
            it["schemaVersion"] = JsonPrimitive(41)
            if ("profile" in root) it["profile"] = profile(root.obj("profile"))
            if ("profiles" in root) it["profiles"] = JsonArray(root.array("profiles").map { row -> profile(row.jsonObject) })
        })
    }

    /**
     * Schema 39 had one chart: a sensor or the equalizer (a sensor stayed stored but unused while
     * the equalizer was on) and one chart color. It becomes a single lane with that color.
     */
    private fun upgradeCharts(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 39L) return root
        fun profile(profile: JsonObject): JsonObject {
            val visual = profile.obj("appearance").toMutableMap()
            val palette = visual["palette"]?.jsonObject
            val color = palette?.get("chart")
            if (palette != null) visual["palette"] = JsonObject(palette - "chart")
            val equalizer = visual.remove("equalizer")?.jsonPrimitive?.also { require(!it.isString) }?.boolean
                ?: error("Missing equalizer.")
            val chart = visual.remove("chart")?.takeUnless { it == JsonNull }
            val source = if (equalizer) JsonPrimitive(EqualizerChartKey) else chart
            visual["charts"] = JsonArray(listOfNotNull(source?.let {
                JsonObject(buildMap { put("source", it); color?.let { argb -> put("color", argb) } })
            }))
            visual["chartGapDp"] = JsonPrimitive(0)
            return JsonObject(profile + ("appearance" to JsonObject(visual)))
        }
        val upgraded = root.toMutableMap()
        upgraded["schemaVersion"] = JsonPrimitive(40)
        if ("profile" in root) upgraded["profile"] = profile(root.obj("profile"))
        if ("profiles" in root) upgraded["profiles"] = JsonArray(root.array("profiles").map { profile(it.jsonObject) })
        return JsonObject(upgraded)
    }

    /** Schema 38 shared custom presentation; seed every profile before normal strict decoding. */
    private fun upgradePresentation(root: JsonObject): JsonObject {
        if (root.number("schemaVersion") != 38L) return root
        val fields = mapOf("range" to "range", "icon" to "icon", "gaugeLabel" to "gaugeLabel",
            "readingTemplate" to "readingTemplate", "displayUnit" to "unit", "alert" to "alert")
        val library = root.array("customSensors").map { it.jsonObject }
        require(library.map { it.text("id") }.distinct().size == library.size) { "Duplicate custom sensor IDs." }
        val defaults = library.associate { sensor -> sensor.text("id") to
            sensor.filterKeys { it in fields }.mapKeys { fields.getValue(it.key) } }
        fun profile(profile: JsonObject): JsonObject = JsonObject(profile + ("metrics" to JsonArray(
            profile.array("metrics").map { element ->
                val row = element.jsonObject
                // Preserve explicit rows from the interim template-only build as well.
                JsonObject(defaults[row.text("id")].orEmpty() + row)
            })))
        val upgraded = root.toMutableMap()
        upgraded["schemaVersion"] = JsonPrimitive(39)
        upgraded["customSensors"] = JsonArray(library.map { JsonObject(it.filterKeys { key -> key !in fields }) })
        if ("profile" in root) upgraded["profile"] = profile(root.obj("profile"))
        if ("profiles" in root) upgraded["profiles"] = JsonArray(root.array("profiles").map { profile(it.jsonObject) })
        return JsonObject(upgraded)
    }

    fun read(input: InputStream): Import = decode(readText(input, MaxBytes))

    /**
     * Up to [limit] bytes of UTF-8 text; longer input fails as too large for its kind
     * (a backup's limit is [BackupMaxBytes], a profile's [MaxBytes]).
     */
    fun readText(input: InputStream, limit: Int = BackupMaxBytes): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() <= limit) {
            val count = input.read(buffer, 0, minOf(buffer.size, limit + 1 - output.size()))
            if (count < 0) break
            if (count > 0) output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        if (bytes.size > limit) throw ProfileDocumentException(
            if (limit == MaxBytes) ProblemKind.ProfileTooLarge(MaxBytes / 1024) else ProblemKind.BackupTooLarge(limit / 1024))
        return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    }

    /** The document's `format` field (a profile or a backup), or null when it has none or is not JSON. */
    fun formatOf(text: String): String? = try {
        (json.parseToJsonElement(text) as? JsonObject)?.get("format")?.let { it as? JsonPrimitive }
            ?.takeIf { it.isString }?.content
    } catch (_: kotlinx.serialization.SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** One profile with the whole custom sensor library (a profile's copy of it is the library). */
    fun export(profile: PanelProfile): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("format", ProfileFormat)
        put("schemaVersion", CurrentVersion)
        put("customSensors", encodeLibrary(profile.content.appearance.customLibrary()))
        put("profile", encodeProfile(profile, portable = true))
    })

    /** Its custom sensors are the file's library; the store keeps this device's own where IDs match. */
    fun decode(text: String): Import {
        val root = upgrade(parse(text))
        if (root.text("format") != ProfileFormat) throw ProfileDocumentException(ProblemKind.NotProfile())
        if (root.number("schemaVersion") != CurrentVersion.toLong()) throw ProfileDocumentException(ProblemKind.UnsupportedProfileVersion())
        val profile = decodeProfile(root.obj("profile"), "import-preview", 0, decodeLibrary(root.array("customSensors")))
        return Import(profile.name, profile.content.copy(sampling = profile.content.sampling.copy(storageVolume = "internal")))
    }

    fun encodeCollection(value: ProfileCollection): String =
        json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("schemaVersion", CurrentVersion)
            put("activeId", value.activeId)
            put("customSensors", encodeLibrary(value.customLibrary))
            putJsonArray("profiles") { value.profiles.forEach { add(encodeProfile(it, portable = false)) } }
        })

    fun decodeCollection(text: String): ProfileCollection {
        // Local storage has no import file-size/profile-count cap.
        val root = upgrade(json.parseToJsonElement(text).jsonObject)
        require(root.number("schemaVersion") == CurrentVersion.toLong()) { "Unsupported profile schema version." }
        val library = decodeLibrary(root.array("customSensors"))
        return ProfileCollection(root.text("activeId"), root.array("profiles").map {
            val obj = it.jsonObject
            decodeProfile(obj, obj.text("id"), obj.number("revision"), library)
        })
    }

    /**
     * Everything of the app: every profile in list order, which one is active, the custom sensor
     * library and the [AppSettings] outside profiles. Profile IDs, revisions and external volume
     * indexes never travel (restore gives fresh IDs); secrets kept outside profiles never do.
     */
    fun exportBackup(collection: ProfileCollection, settings: AppSettings): String =
        json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("format", BackupFormat)
            put("schemaVersion", CurrentVersion)
            put("activeProfile", collection.profiles.indexOfFirst { it.id == collection.activeId })
            put("customSensors", encodeLibrary(collection.customLibrary))
            putJsonArray("profiles") { collection.profiles.forEach { add(encodeProfile(it, portable = true)) } }
            put("settings", encodeSettings(settings))
        })

    /** A backup document; [Backup.collection] gives it fresh profile IDs. */
    fun decodeBackup(text: String): Backup {
        val root = upgrade(parse(text, BackupMaxBytes))
        if (root.text("format") != BackupFormat) throw ProfileDocumentException(ProblemKind.NotProfile())
        if (root.number("schemaVersion") != CurrentVersion.toLong()) throw ProfileDocumentException(ProblemKind.UnsupportedProfileVersion())
        require(root.keys == setOf("format", "schemaVersion", "activeProfile", "customSensors", "profiles", "settings")) {
            "Unsupported backup fields."
        }
        val library = decodeLibrary(root.array("customSensors"))
        val profiles = root.array("profiles").mapIndexed { index, element ->
            val profile = decodeProfile(element.jsonObject, "backup-$index", 0, library)
            Import(profile.name, profile.content.copy(sampling = profile.content.sampling.copy(storageVolume = "internal")))
        }
        require(profiles.isNotEmpty()) { "A backup has at least one profile." }
        val active = root.int("activeProfile")
        require(active in profiles.indices) { "Unknown active profile." }
        return Backup(profiles, active, decodeSettings(root.obj("settings")))
    }

    private val SettingsKeys = setOf("sensorOrder", "swatches", "hideCoolToolNotifications", "runOnStartup",
        "shellLinkAutoReconnect", "homeAssistantAddress", "sections")

    private fun encodeSettings(value: AppSettings) = buildJsonObject {
        putJsonArray("sensorOrder") { value.sensorOrder.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("swatches") { value.swatches.forEach { add(JsonPrimitive(it)) } }
        put("hideCoolToolNotifications", value.hideCoolToolNotifications)
        put("runOnStartup", value.runOnStartup)
        put("shellLinkAutoReconnect", value.shellLinkAutoReconnect)
        put("homeAssistantAddress", value.homeAssistantAddress)
        putJsonObject("sections") { value.sections.toSortedMap().forEach { (key, open) -> put(key, open) } }
    }

    private fun decodeSettings(root: JsonObject): AppSettings {
        require(root.keys == SettingsKeys) { "Unsupported or missing app settings." }
        return AppSettings(
            sensorOrder = root.array("sensorOrder").map { it.jsonPrimitive.also { key -> require(key.isString) }.content },
            swatches = root.array("swatches").map { it.jsonPrimitive.also { color -> require(!color.isString) }.long },
            hideCoolToolNotifications = root.bool("hideCoolToolNotifications"),
            runOnStartup = root.bool("runOnStartup"),
            shellLinkAutoReconnect = root.bool("shellLinkAutoReconnect"),
            homeAssistantAddress = root.text("homeAssistantAddress"),
            sections = root.obj("sections").mapValues { (_, open) -> open.jsonPrimitive.also { require(!it.isString) }.boolean },
        )
    }

    private fun parse(text: String, limit: Int = MaxBytes): JsonObject {
        if (text.toByteArray(Charsets.UTF_8).size > limit) throw ProfileDocumentException(
            if (limit == MaxBytes) ProblemKind.ProfileTooLarge(MaxBytes / 1024) else ProblemKind.BackupTooLarge(limit / 1024))
        var depth = 0
        var quoted = false
        var escaped = false
        var stringStart = 0
        val objectKeys = mutableListOf<MutableSet<String>?>()
        val expectingKey = mutableListOf<Boolean>()
        text.forEachIndexed { index, char ->
            if (quoted) {
                if (escaped) escaped = false else if (char == '\\') escaped = true else if (char == '"') {
                    quoted = false
                    val value = json.parseToJsonElement(text.substring(stringStart, index + 1)).jsonPrimitive.content
                    if (value.length > 1024) throw ProfileDocumentException(ProblemKind.ProfileStringTooLong(1024))
                    if (expectingKey.lastOrNull() == true) {
                        if (!objectKeys.last()!!.add(value)) throw ProfileDocumentException(ProblemKind.DuplicateProfileField())
                        expectingKey[expectingKey.lastIndex] = false
                    }
                }
            } else when (char) {
                '"' -> { quoted = true; stringStart = index }
                '{', '[' -> {
                    depth++; if (depth > 16) throw ProfileDocumentException(ProblemKind.ProfileTooDeep(16))
                    objectKeys += if (char == '{') mutableSetOf<String>() else null
                    expectingKey += char == '{'
                }
                ',' -> if (objectKeys.lastOrNull() != null) expectingKey[expectingKey.lastIndex] = true
                '}', ']' -> {
                    depth--; require(depth >= 0)
                    objectKeys.removeAt(objectKeys.lastIndex)
                    expectingKey.removeAt(expectingKey.lastIndex)
                }
            }
        }
        require(!quoted && depth == 0) { "Truncated profile." }
        return json.parseToJsonElement(text).jsonObject
    }

    private fun encodeLibrary(library: CustomLibrary) = buildJsonArray {
        library.sensors.forEach { sensor ->
            val id = sensor.id
            addJsonObject {
                put("id", id.storageKey); put("title", sensor.title)
                put("shortLabel", sensor.shortLabel); put("unit", sensor.unit.name)
                sensor.recipe?.let { put("recipe", CustomRecipeCodec.encode(it)) }
                sensor.preset?.let { put("preset", it) }
                sensor.binding?.let { putJsonObject("binding") { put("kind", it.kind.name); put("location", it.location) } }
            }
        }
    }

    private val SensorKeys = setOf("id", "title", "shortLabel", "unit", "recipe", "binding", "preset")

    private fun decodeLibrary(array: JsonArray): CustomLibrary {
        val entries = array.map { it.jsonObject }
        val sensors = entries.map { entry ->
            require(entry.keys.all { it in SensorKeys }) { "Unsupported custom sensor fields." }
            val binding = entry["binding"]?.jsonObject?.let {
                require(it.keys == setOf("kind", "location"))
                CustomBinding(CustomSourceKind.valueOf(it.text("kind")), it.text("location"))
            }
            CustomSensor(PanelMetric.fromStorageKey(entry.text("id")), entry.text("title"), entry.text("shortLabel"),
                MetricUnit.valueOf(entry.text("unit")), entry["recipe"]?.jsonObject?.let(CustomRecipeCodec::decode),
                binding, if ("preset" in entry) entry.text("preset") else null)
        }
        require(sensors.map { it.id }.distinct().size == sensors.size) { "Duplicate custom sensor IDs." }
        return CustomLibrary(sensors)
    }

    private fun encodeProfile(value: PanelProfile, portable: Boolean) = buildJsonObject {
        if (!portable) { put("id", value.id); put("revision", value.revision) }
        put("name", value.name)
        val content = value.content
        val appearance = content.appearance
        putJsonObject("appearance") {
            if (appearance.palette != PanelPalette()) putJsonObject("palette") {
                val palette = appearance.palette
                palette.text?.let { put("text", it) }; palette.alert?.let { put("alert", it) }
                palette.background?.let { put("background", it) }
                putJsonObject("sensors") {
                    palette.sensors.forEach { (id, colors) ->
                        putJsonObject(id.storageKey) {
                            colors.text?.let { put("text", it) }; colors.alert?.let { put("alert", it) }
                        }
                    }
                }
            }
            put("textSp", dimension(appearance.textSp))
            put("gaugeCaption", appearance.gaugeCaption.name)
            put("textSpacingDp", appearance.textSpacingDp)
            put("iconSpacingPercent", appearance.iconSpacingPercent)
            put("gaugePlacement", appearance.gaugePlacement.name)
            put("gaugeOrientation", appearance.gaugeOrientation.name)
            appearance.gaugeLengthDp?.let { put("gaugeLengthDp", it) }
            put("font", appearance.font.storageKey)
            put("cornerRadiusDp", dimension(appearance.cornerRadiusDp))
            put("textBlockVerticalPaddingDp", appearance.textBlockVerticalPaddingDp)
            put("fontBold", appearance.fontBold)
            put("fontItalic", appearance.fontItalic)
            put("textOutlineDp", JsonPrimitive(kotlin.math.round(appearance.textOutlineDp * 10.0) / 10.0))
            appearance.textOutlineArgb?.let { put("textOutlineColor", it) }
            put("minimumHeightDp", appearance.minimumHeightDp)
            put("gaugeSpacingDp", dimension(appearance.gaugeSpacingDp))
            put("textBlockPaddingDp", appearance.textBlockPaddingDp)
            put("colorGaugeCaptions", appearance.colorGaugeCaptions)
            put("widthDp", appearance.widthDp); put("gaugeHeightDp", appearance.gaugeHeightDp)
            put("gaugeWidthDp", appearance.gaugeWidthDp?.let(::dimension) ?: JsonNull)
            putJsonArray("charts") {
                appearance.charts.forEach { lane ->
                    addJsonObject {
                        put("source", lane.metric?.storageKey ?: EqualizerChartKey)
                        if (lane.weight != DefaultChartWeight) put("weight", lane.weight)
                    }
                }
            }
            put("chartGapDp", dimension(appearance.chartGapDp))
            putJsonArray("chartSettings") {
                appearance.chartSettings.filterValues { it != ChartSettings() }.forEach { (source, setting) ->
                    addJsonObject {
                        put("source", (source as? ChartSource.History)?.metric?.storageKey ?: EqualizerChartKey)
                        setting.opacityPercent?.let { put("opacityPercent", it) }
                        setting.intervalMillis?.let { put("intervalMillis", it) }
                        setting.barWidthDp?.let { put("barWidthDp", dimension(it)) }
                    }
                }
            }
            put("chartBarWidthDp", dimension(appearance.chartBarWidthDp))
            put("chartOpacityPercent", appearance.chartOpacityPercent)
            put("equalizerSource", appearance.equalizerSource.name)
            put("equalizerFftSize", appearance.equalizerFftSize)
            put("equalizerMillis", appearance.equalizerMillis)
            put("equalizerPlaybackFftSize", appearance.equalizerPlaybackFftSize)
            put("equalizerMinimumHz", appearance.equalizerMinimumHz)
            put("equalizerMaximumHz", appearance.equalizerMaximumHz)
            put("equalizerSlopeTenthsDb", appearance.equalizerSlopeTenthsDb)
            put("equalizerDecayMillis", appearance.equalizerDecayMillis)
            put("audioLevelMode", appearance.audioLevelMode.name)
            put("audioLevelDecayMillis", appearance.audioLevelDecayMillis)
            put("bypassTouches", appearance.bypassTouches)
            put("chartMillis", appearance.chartMillis)
            put("labelHorizontalAlignment", appearance.labelHorizontalAlignment.name)
            put("labelVerticalAlignment", appearance.labelVerticalAlignment.name)
            put("labelHorizontalPaddingDp", appearance.labelHorizontalPaddingDp)
            put("labelVerticalPaddingDp", appearance.labelVerticalPaddingDp)
            putJsonArray("labelColumnWidthsDp") { appearance.labelColumnWidthsDp.forEach { add(JsonPrimitive(it)) } }
            fun rows(key: String, rows: List<List<PanelMetric>>) {
                putJsonArray(key) { rows.forEach { row -> add(JsonArray(row.map { JsonPrimitive(it.storageKey) })) } }
            }
            rows("gaugeRows", appearance.gaugeRows)
            rows("labelRows", appearance.labelRows)
            putJsonObject("cpuRanges") {
                appearance.cpuRanges.forEach { (method, range) ->
                    putJsonObject(method.id) { put("min", range.minimum); put("max", range.maximum) }
                }
            }
        }
        putJsonObject("sampling") {
            val sampling = content.sampling
            put("globalMillis", sampling.globalMillis)
            put("processMillis", sampling.processMillis)
            put("networkMillis", sampling.networkMillis)
            put("cpuPolicy", sampling.cpuPolicy)
            put("cpuMethod", sampling.cpuMethod.id)
            put("cpuShowRaw", sampling.cpuShowRaw)
            put("memoryMethod", sampling.memoryMethod.id)
            put("diskMethod", sampling.diskMethod.id)
            // A device's volume index is not a portable binding.
            put("storageVolume", if (portable) "internal" else sampling.storageVolume)
            put("clockPattern", sampling.clockPattern)
            putJsonObject("network") {
                val network = sampling.network
                put("download", network.download.key); put("upload", network.upload.key)
                put("dataUsage", network.dataUsage.key); put("direction", network.direction.key)
            }
            putJsonObject("notifications") {
                val notifications = sampling.notifications
                put("count", notifications.count.key)
                put("ongoing", notifications.ongoing); put("silent", notifications.silent)
                putJsonArray("hiddenKinds") {
                    NotificationKind.entries.filter { it in notifications.hiddenKinds }.forEach { add(JsonPrimitive(it.key)) }
                }
            }
        }
        putJsonObject("positions") {
            listOf("portrait" to content.positions.portrait, "landscape" to content.positions.landscape).forEach { (key, position) ->
                putJsonObject(key) { put("x", position.x); put("y", position.y) }
            }
        }
        putJsonArray("metrics") {
            appearance.order.forEach { metric ->
                add(buildJsonObject {
                    put("id", metric.storageKey)
                    put("label", metric in appearance.visibleMetrics); put("gauge", metric in appearance.gauges)
                    put("enabled", metric !in appearance.disabledMetrics)
                    when (val rate = content.sampling.overrides[metric]) {
                        null -> put("refresh", JsonNull)
                        RefreshRate.Global -> put("refresh", "global")
                        RefreshRate.Recommended -> put("refresh", "recommended")
                        is RefreshRate.Custom -> { put("refresh", "custom"); put("millis", rate.millis) }
                    }
                    appearance.labelSpaces[metric]?.let { put("labelSpaces", it) }
                    appearance.gaugeWidths[metric]?.let { put("gaugeWidthDp", dimension(it)) }
                    appearance.textStates[metric]?.let { names ->
                        putJsonObject("states") { names.forEach { (state, text) -> put(state, text) } }
                    }
                    appearance.amounts[metric]?.let { put("show", it.key) }
                    appearance.readingTemplates[metric]?.let { put("readingTemplate", it) }
                    appearance.sensorIcons[metric]?.let { put("icon", it) }
                    appearance.shortLabels[metric]?.let { put("gaugeLabel", it) }
                    appearance.alerts[metric]?.let { putAlert(it) }
                    appearance.displayUnits[metric]?.let { put("unit", it.key) }
                    appearance.ranges[metric]?.let { range ->
                        putJsonObject("range") { put("min", range.minimum); put("max", range.maximum) }
                    }
                })
            }
        }
    }

    private fun decodeProfile(root: JsonObject, id: String, revision: Long, library: CustomLibrary): PanelProfile {
        val name = root.text("name")
        val registry = SensorRegistry(library.sensors)
        val rows = root.array("metrics").map { it.jsonObject }
        val ids = rows.map { it.text("id") }
        require(ids.all { it.matches(Regex("[a-z][a-z0-9_]{0,79}")) } && ids.distinct().size == ids.size) {
            "Invalid or duplicate metric IDs."
        }
        val known = registry.ids.associateBy { it.storageKey }
        require(ids.none { it.startsWith("custom_") && it !in known }) { "Custom row has no definition." }
        require(registry.customSensors.all { it.id.storageKey in ids }) { "Custom sensor must have a row." }
        val selected = mutableSetOf<PanelMetric>()
        val disabled = mutableSetOf<PanelMetric>()
        val gauges = mutableSetOf<PanelMetric>()
        val order = mutableListOf<PanelMetric>()
        val rates = mutableMapOf<PanelMetric, RefreshRate>()
        val readingTemplates = mutableMapOf<PanelMetric, String>()
        val alerts = mutableMapOf<PanelMetric, SensorAlert>()
        val ranges = mutableMapOf<PanelMetric, PlotRange>()
        val icons = mutableMapOf<PanelMetric, String>()
        val shortLabels = mutableMapOf<PanelMetric, String>()
        val displayUnits = mutableMapOf<PanelMetric, DisplayUnit>()
        val gaugeWidths = mutableMapOf<PanelMetric, Float>()
        val amounts = mutableMapOf<PanelMetric, AmountShown>()
        val textStates = mutableMapOf<PanelMetric, Map<String, String>>()
        val labelSpaces = mutableMapOf<PanelMetric, Int>()
        rows.forEach { row ->
            // Rows of sensors this build does not know (from a newer export) are left out.
            val metric = known[row.text("id")] ?: return@forEach
            if (!row.bool("enabled")) disabled += metric
            order += metric
            // Internal capacity sources (total RAM/storage) are not panel sensors.
            val listed = registry[metric].listed
            if (listed && row.bool("label")) selected += metric
            if (listed && row.bool("gauge")) gauges += metric
            if (row.getValue("refresh") != JsonNull) {
                rates[metric] = when (row.text("refresh")) {
                    "global" -> RefreshRate.Global
                    "recommended" -> RefreshRate.Recommended
                    "custom" -> RefreshRate.Custom(row.interval("millis", maximum = MaxNetworkIntervalMillis))
                    else -> error("Unknown refresh mode.")
                }
            }
            if ("labelSpaces" in row) labelSpaces[metric] = row.int("labelSpaces")
            if ("readingTemplate" in row) readingTemplates[metric] = row.text("readingTemplate")
            if ("icon" in row) icons[metric] = row.text("icon")
            if ("gaugeLabel" in row) shortLabels[metric] = row.text("gaugeLabel")
            if ("gaugeWidthDp" in row) gaugeWidths[metric] = row.dimension("gaugeWidthDp")
            if ("states" in row) textStates[metric] = row.obj("states").mapValues { (_, text) -> text.jsonPrimitive.content }
            if ("show" in row) amounts[metric] = AmountShown.fromKey(row.text("show"))
            if ("unit" in row) displayUnits[metric] = DisplayUnit.fromKey(row.text("unit"))
            if ("range" in row) ranges[metric] = row.obj("range").range()
            if ("alert" in row) alerts[metric] = row.alert()
        }
        val visual = root.obj("appearance")
        fun JsonObject.argb(key: String): Long? = if (key in this) number(key).also {
            require(it in 0..0xFFFFFFFFL)
        } else null
        val palette = visual["palette"]?.jsonObject?.let { colors ->
            require(colors.keys.all { it in setOf("text", "alert", "background", "sensors") })
            PanelPalette(colors.argb("text"), colors.argb("background"),
                colors.obj("sensors").mapNotNull { (key, element) ->
                    val sensor = element.jsonObject
                    require(sensor.keys.all { it in setOf("text", "alert") })
                    known[key]?.let { it to SensorPalette(sensor.argb("text"), sensor.argb("alert")) }
                }.toMap(), colors.argb("alert"))
        } ?: PanelPalette()
        fun rows(key: String): List<List<PanelMetric>> = visual.array(key).map { row ->
            row.jsonArray.also { require(it.isNotEmpty()) { "Empty manual row." } }.map { element ->
                val value = element.jsonPrimitive.also { require(it.isString) }.content
                known[value]
            }.filterNotNull().filter { registry[it].listed }.distinct()
        }.filter { it.isNotEmpty() }
        val charts = visual.array("charts").mapNotNull { element ->
            val lane = element.jsonObject
            require(lane.keys.all { it in setOf("source", "weight") }) { "Unsupported chart fields." }
            val key = lane.text("source")
            val source = if (key == EqualizerChartKey) ChartSource.Equalizer else {
                require(key in ids) { "Chart metric must have a row." }
                // Lanes of sensors this build does not know (from a newer export) are left out.
                ChartSource.History(known[key]?.takeIf { registry[it].listed } ?: return@mapNotNull null)
            }
            ChartLane(source, if ("weight" in lane) lane.int("weight") else DefaultChartWeight)
        }
        val chartSettings = visual.array("chartSettings").mapNotNull { element ->
            val row = element.jsonObject
            require(row.keys.all { it in setOf("source", "opacityPercent", "intervalMillis", "barWidthDp") })
            val key = row.text("source")
            val source = if (key == EqualizerChartKey) ChartSource.Equalizer else {
                require(key in ids) { "Chart metric must have a row." }
                ChartSource.History(known[key]?.takeIf { registry[it].listed } ?: return@mapNotNull null)
            }
            source to ChartSettings(if ("opacityPercent" in row) row.int("opacityPercent") else null, if ("intervalMillis" in row) row.interval("intervalMillis") else null,
                if ("barWidthDp" in row) row.dimension("barWidthDp") else null)
        }.also { rows -> require(rows.map { it.first }.distinct().size == rows.size) }.toMap().filterValues { it != ChartSettings() }
        val appearance = PanelAppearance(
            chartSettings = chartSettings,
            audioLevelMode = AudioLevelMode.valueOf(visual.text("audioLevelMode")),
            audioLevelDecayMillis = visual.int("audioLevelDecayMillis"),
            equalizerPlaybackFftSize = visual.int("equalizerPlaybackFftSize"),
            equalizerSource = EqualizerSource.valueOf(visual.text("equalizerSource")),
            equalizerFftSize = visual.int("equalizerFftSize"),
            equalizerMillis = visual.int("equalizerMillis"),
            equalizerMinimumHz = visual.int("equalizerMinimumHz"),
            equalizerMaximumHz = visual.int("equalizerMaximumHz"),
            equalizerSlopeTenthsDb = visual.int("equalizerSlopeTenthsDb"),
            equalizerDecayMillis = visual.int("equalizerDecayMillis"),
            font = PanelFont.fromStorageKey(visual.text("font")),
            cornerRadiusDp = visual.dimension("cornerRadiusDp"),
            gaugeCaption = GaugeCaption.valueOf(visual.text("gaugeCaption")),
            textSpacingDp = visual.int("textSpacingDp"),
            // TODO(debug-phone migration): make required once the phone's profiles carry it.
            iconSpacingPercent = if ("iconSpacingPercent" in visual) visual.int("iconSpacingPercent") else DefaultIconSpacingPercent,
            gaugePlacement = GaugePlacement.valueOf(visual.text("gaugePlacement")),
            gaugeOrientation = GaugeOrientation.valueOf(visual.text("gaugeOrientation")),
            gaugeLengthDp = if ("gaugeLengthDp" in visual) visual.int("gaugeLengthDp") else null,
            sensorIcons = icons, shortLabels = shortLabels, labelSpaces = labelSpaces,
            gaugeWidths = gaugeWidths, amounts = amounts, textStates = textStates,
            disabledMetrics = disabled,
            bypassTouches = visual.bool("bypassTouches"),
            gaugeSpacingDp = visual.dimension("gaugeSpacingDp"),
            textBlockPaddingDp = visual.int("textBlockPaddingDp"),
            textBlockVerticalPaddingDp = visual.int("textBlockVerticalPaddingDp"),
            fontBold = visual.bool("fontBold"),
            fontItalic = visual.bool("fontItalic"),
            textOutlineDp = visual.finite("textOutlineDp").also {
                require(it in 0.0..MaxTextOutlineDp.toDouble()) { "Text outline is out of range." }
            }.toFloat(),
            textOutlineArgb = visual.argb("textOutlineColor"),
            colorGaugeCaptions = visual.bool("colorGaugeCaptions"),
            minimumHeightDp = visual.int("minimumHeightDp"),
            palette = palette,
            registry = registry,
            visibleMetrics = selected, textSp = visual.dimension("textSp"),
            widthDp = visual.int("widthDp"), order = order + (registry.ids - order.toSet()),
            gauges = gauges, charts = charts, chartGapDp = visual.dimension("chartGapDp"), ranges = ranges,
            gaugeHeightDp = visual.int("gaugeHeightDp"),
            gaugeWidthDp = if (visual["gaugeWidthDp"] == JsonNull) null else visual.dimension("gaugeWidthDp"),
            readingTemplates = readingTemplates,
            gaugeRows = rows("gaugeRows"), labelRows = rows("labelRows"),
            labelColumnWidthsDp = visual.array("labelColumnWidthsDp").map { it.jsonPrimitive.also { value -> require(!value.isString) }.int },
            alerts = alerts,
            labelHorizontalAlignment = LabelHorizontalAlignment.valueOf(visual.text("labelHorizontalAlignment")),
            labelVerticalAlignment = LabelVerticalAlignment.valueOf(visual.text("labelVerticalAlignment")),
            labelHorizontalPaddingDp = visual.int("labelHorizontalPaddingDp"),
            labelVerticalPaddingDp = visual.int("labelVerticalPaddingDp"),
            chartBarWidthDp = visual.dimension("chartBarWidthDp"),
            chartOpacityPercent = visual.int("chartOpacityPercent"),
            chartMillis = visual.interval("chartMillis"),
            displayUnits = displayUnits,
            cpuRanges = visual.obj("cpuRanges").map { (id, element) ->
                CpuMethod.entries.single { it.id == id } to element.jsonObject.range()
            }.toMap(),
        )
        val sampling = root.obj("sampling")
        val network = sampling.obj("network").let { stored ->
            NetworkSettings(NetworkChannel.fromKey(stored.text("download")), NetworkChannel.fromKey(stored.text("upload")),
                NetworkChannel.fromKey(stored.text("dataUsage")), DataDirection.fromKey(stored.text("direction")))
        }
        val notifications = sampling.obj("notifications").let { stored ->
            NotificationSettings(
                NotificationCount.fromKey(stored.text("count")), stored.bool("ongoing"), stored.bool("silent"),
                stored.array("hiddenKinds").map {
                    NotificationKind.fromKey(it.jsonPrimitive.also { key -> require(key.isString) }.content)
                }.toSet(),
            )
        }
        val positions = root.obj("positions")
        fun position(key: String): PanelPosition {
            val point = positions.obj(key)
            val x = point.finite("x"); val y = point.finite("y")
            require(x in 0.0..1.0 && y in 0.0..1.0) { "Position must be normalized." }
            return PanelPosition.of(x, y)
        }
        val profile = PanelProfile(id, name, revision, ProfileContent(
            appearance,
            SamplingSettings(sampling.interval("globalMillis"), rates, sampling.text("cpuPolicy"),
                sampling.text("storageVolume"), sampling.text("clockPattern"),
                CpuMethod.entries.single { it.id == sampling.text("cpuMethod") },
                sampling.bool("cpuShowRaw"),
                requireNotNull(MemoryMethod.entries.singleOrNull { it.id == sampling.text("memoryMethod") }) { "Unknown RAM method." },
                requireNotNull(DiskMethod.entries.singleOrNull { it.id == sampling.text("diskMethod") }) { "Unknown disk method." },
                network, sampling.interval("processMillis", minimum = MinProcessMillis), notifications,
                sampling.interval("networkMillis", minimum = MinNetworkMillis, maximum = MaxNetworkIntervalMillis)),
            PanelPositions(position("portrait"), position("landscape")),
        ))
        // Definitions are shared; row presentation belongs to this profile.
        return profile.copy(content = profile.content.withCustomLibrary(library))
    }

    private fun JsonObject.obj(key: String) = getValue(key).jsonObject
    private fun JsonObject.array(key: String) = getValue(key).jsonArray
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.also { require(it.isString) }.content
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.long
    private fun JsonObject.interval(key: String, minimum: Long = 250, maximum: Long = MaxIntervalMillis): Long =
        number(key).also { require(it in minimum..maximum) }
    private fun JsonObject.range() = PlotRange(finite("min"), finite("max"))

    /** `{"below": x, "above": y}`; a missing threshold is Off, so `{}` turns every alert off. */
    private fun JsonObjectBuilder.putAlert(alert: SensorAlert) = putJsonObject("alert") {
        alert.below?.let { put("below", it) }; alert.above?.let { put("above", it) }
    }

    private fun JsonObject.alert(): SensorAlert {
        val value = obj("alert")
        require(value.keys.all { it == "below" || it == "above" })
        return SensorAlert(if ("below" in value) value.finite("below") else null,
            if ("above" in value) value.finite("above") else null)
    }

    private fun JsonObject.int(key: String): Int {
        val value = number(key)
        require(value in Int.MIN_VALUE..Int.MAX_VALUE)
        return value.toInt()
    }
    // Whole values keep the integer JSON representation.
    private fun dimension(value: Float): JsonPrimitive =
        if (value % 1f == 0f) JsonPrimitive(value.toInt()) else JsonPrimitive(value)

    private fun JsonObject.dimension(key: String): Float {
        val number = finite(key)
        require(number * 2 == kotlin.math.floor(number * 2))
        return number.toFloat().also { require(it.toDouble() == number) }
    }
    private fun JsonObject.bool(key: String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.boolean
    private fun JsonObject.finite(key: String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.double.also { require(it.isFinite()) }
}
