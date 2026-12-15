package ds.cooltool.metrics

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a Home Assistant custom source reads (`docs/custom-sensors.md`): one entity's state, or one
 * of its [attribute]s. Stored as the binding location `entity_id` or `entity_id/attribute`; an entity ID
 * never contains a slash, so everything after the first one is the attribute name.
 */
data class HomeAssistantEntityRef(val entityId: String, val attribute: String? = null) {
    init {
        need(validId(entityId)) { ProblemKind.NotEntityId() }
        require(attribute == null || attribute.length in 1..MaxAttribute && attribute.none(Char::isISOControl))
    }

    val location: String get() = if (attribute == null) entityId else "$entityId/$attribute"
    val domain: String get() = entityId.substringBefore('.')

    companion object {
        const val MaxAttribute = 255
        private val id = Regex("[a-z0-9_]{1,64}\\.[a-z0-9_]{1,255}")

        fun validId(entityId: String) = id.matches(entityId)

        fun parse(location: String): HomeAssistantEntityRef? {
            val entityId = location.substringBefore('/')
            val attribute = if ('/' in location) location.substringAfter('/') else null
            return try { HomeAssistantEntityRef(entityId, attribute) } catch (_: IllegalArgumentException) { null }
        }
    }
}

/** The server address and long-lived access token set up on this device; never part of a profile. */
object HomeAssistantServer {
    const val MaxAddress = 512
    const val MaxToken = 4096

    /** A whole state list is far larger than one reading; it is read only for the entity chooser. */
    const val MaxStatesBytes = 16 * 1024 * 1024
    /** One entity, attributes included: some integrations keep tens of KiB of history there. */
    const val MaxEntityBytes = 1024 * 1024

    /** Why [address] cannot be used, or null. Never quotes the address. */
    fun addressProblem(address: String): Problem? {
        val text = address.trim()
        if (text.isEmpty()) return ProblemKind.EnterServerAddress()
        if (text.length > MaxAddress) return ProblemKind.UpToCharacters(MaxAddress)
        HttpAddress.problem(text)?.let { return it }
        val uri = java.net.URI(text)
        return when {
            uri.rawUserInfo != null -> ProblemKind.AddressWithoutUser()
            uri.rawQuery != null || uri.rawFragment != null -> ProblemKind.AddressWithoutQuery()
            else -> null
        }
    }

    /** Why [token] cannot be used, or null. Never quotes the token. */
    fun tokenProblem(token: String): Problem? = when {
        token.isBlank() -> ProblemKind.PasteToken()
        token.trim().length > MaxToken -> ProblemKind.UpToCharacters(MaxToken)
        token.trim().any { it.isWhitespace() || it.isISOControl() || it.code > 126 } -> ProblemKind.NotToken()
        else -> null
    }

    /** The address as requests use it: trimmed, without a trailing slash. */
    fun base(address: String) = address.trim().trimEnd('/')

    fun apiUrl(address: String) = base(address) + "/api/"
    fun statesUrl(address: String) = base(address) + "/api/states"
    fun entityUrl(address: String, entityId: String): String {
        require(HomeAssistantEntityRef.validId(entityId))
        return statesUrl(address) + "/" + entityId
    }

    fun authorization(token: String) = "Bearer " + token.trim()
}

/** A read that produced no value; [message] and [brief] never contain the address, token or a reading. */
class HomeAssistantFailure(val problem: Problem, val brief: String) : IllegalArgumentException(problem.english)

/** One attribute as the chooser lists it: a single value as text, never a list or an object. */
data class HomeAssistantAttribute(val name: String, val text: String)

/** One entity from `/api/states`. */
data class HomeAssistantEntity(
    val entityId: String,
    val name: String,
    val state: String,
    val unit: String?,
    val deviceClass: String?,
    /** Single-valued attributes a sensor can read, in the server's order, metadata left out. */
    val attributes: List<HomeAssistantAttribute>,
    val displayPrecision: Int? = null,
    /** The unit attributes named like temperature use, when the entity states one (weather). */
    val temperatureUnit: String? = null,
) {
    val domain: String get() = entityId.substringBefore('.')
    fun attribute(name: String) = attributes.firstOrNull { it.name == name }
}

object HomeAssistantStates {
    private val json = Json { ignoreUnknownKeys = true }

    /** Attributes that describe the entity rather than measure something. */
    private val metadata = setOf(
        "friendly_name", "unit_of_measurement", "device_class", "icon", "entity_picture", "supported_features",
        "attribution", "access_token", "state_class", "display_precision", "restored", "editable",
    )

    /** Every entity of a `/api/states` response, sorted by name; malformed entries are skipped. */
    fun parseList(text: String): List<HomeAssistantEntity> {
        val root = try { json.parseToJsonElement(text) } catch (_: SerializationException) {
            throw HomeAssistantFailure(ProblemKind.NotStateList(), Brief.BadData)
        }
        val items = root as? JsonArray ?: throw HomeAssistantFailure(ProblemKind.NotStateList(), Brief.BadData)
        return items.mapNotNull { (it as? JsonObject)?.let(::entityOrNull) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, HomeAssistantEntity::name).thenBy { it.entityId })
    }

    /** One `/api/states/<entity_id>` response. */
    fun parseEntity(text: String): HomeAssistantEntity {
        val root = try { json.parseToJsonElement(text) } catch (_: SerializationException) { null }
        return (root as? JsonObject)?.let(::entityOrNull) ?: throw HomeAssistantFailure(ProblemKind.NotEntity(), Brief.BadData)
    }

    /**
     * The text [ref] reads from [entity]: its state or the attribute's value. An `unavailable` or
     * `unknown` state, a missing attribute and an empty value are failures, never a zero.
     */
    fun value(entity: HomeAssistantEntity, ref: HomeAssistantEntityRef): String {
        val attribute = ref.attribute
        if (attribute == null) return when (entity.state) {
            "unavailable" -> throw HomeAssistantFailure(ProblemKind.EntityUnavailable(), Brief.Offline)
            "unknown", "" -> throw HomeAssistantFailure(ProblemKind.StateUnknown(), Brief.NoData)
            else -> entity.state
        }
        val value = entity.attribute(attribute) ?: throw HomeAssistantFailure(ProblemKind.NoSuchAttribute(), Brief.NoData)
        if (value.text.isEmpty()) throw HomeAssistantFailure(ProblemKind.AttributeEmpty(), Brief.NoData)
        return value.text
    }

    private fun entityOrNull(item: JsonObject): HomeAssistantEntity? {
        val id = (item["entity_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (!HomeAssistantEntityRef.validId(id)) return null
        val state = (item["state"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val attributes = item["attributes"] as? JsonObject ?: JsonObject(emptyMap())
        fun text(key: String) = (attributes[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        val values = attributes.mapNotNull { (key, value) ->
            if (key in metadata || key.isEmpty() || key.length > HomeAssistantEntityRef.MaxAttribute ||
                key.any(Char::isISOControl)) null
            else scalar(value)?.let { HomeAssistantAttribute(key, it) }
        }
        return HomeAssistantEntity(
            id, text("friendly_name")?.take(200) ?: id, state.take(255), text("unit_of_measurement"), text("device_class"), values,
            (attributes["display_precision"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it in 0..6 },
            text("temperature_unit"),
        )
    }

    /** A number, text or true/false as written; null for null, lists and objects. */
    private fun scalar(value: JsonElement): String? = when {
        value is JsonNull || value !is JsonPrimitive -> null
        else -> value.content.takeIf { it.length <= 255 && it.none { c -> c == '\n' || c == '\r' } }
    }
}

/**
 * One entity the chooser lists for a search. [matchedAttributes] are the attributes whose name
 * matched the query: the chooser opens the entity's branch to them. Empty without a query.
 */
data class HomeAssistantMatch(val entity: HomeAssistantEntity, val matchedAttributes: List<HomeAssistantAttribute>)

/**
 * Entities whose name, ID or an attribute name contains every word of [query]
 * (any case). An attribute matches when its name, or the entity's name and ID together with it, has them all.
 */
fun List<HomeAssistantEntity>.search(query: String): List<HomeAssistantMatch> {
    val words = query.lowercase().split(' ', '_', '.').filter { it.isNotBlank() }
    return mapNotNull { entity ->
        if (words.isEmpty()) return@mapNotNull HomeAssistantMatch(entity, emptyList())
        val own = (entity.name + " " + entity.entityId.replace('_', ' ').replace('.', ' ')).lowercase()
        val byEntity = words.all { it in own }
        val attributes = entity.attributes.filter { attribute ->
            val name = attribute.name.lowercase().replace('_', ' ')
            words.any { it in name } && words.all { it in name || it in own }
        }
        if (byEntity || attributes.isNotEmpty()) HomeAssistantMatch(entity, attributes) else null
    }
}

/** How a chosen entity or attribute starts out as a sensor; the user can change all of it afterwards. */
data class HomeAssistantSuggestion(
    val title: String,
    val kind: HomeAssistantValueKind,
    val suffix: String = "",
    val decimals: Int = 0,
    val range: PlotRange? = null,
    val onText: String? = null,
    val offText: String? = null,
)

enum class HomeAssistantValueKind { Number, Text, OnOff }

/** Domains whose state is on or off. */
private val OnOffDomains = setOf("binary_sensor", "switch", "light", "input_boolean", "fan", "automation", "siren", "remote")

/**
 * The sensor icon (a Cockpit icon name) for an entity or attribute: by the attribute's name, else the
 * device class and domain; Home when nothing matches.
 */
fun HomeAssistantEntity.suggestIcon(attribute: String? = null): String {
    val kind = (attribute ?: deviceClass ?: "").lowercase()
    fun has(vararg words: String) = words.any { it in kind }
    return when {
        has("temperature") -> "Temperature"
        has("humidity", "moisture") -> "Droplet"
        has("battery") -> "Battery"
        has("voltage") -> "Voltage"
        has("current") -> "Current"
        has("power", "energy") -> "PowerLine"
        has("illuminance", "brightness") -> "Brightness"
        has("frequency") -> "Frequency"
        has("signal") -> "Antenna"
        has("connectivity") -> "Network"
        has("motion", "occupancy", "presence") -> "Eye"
        has("smoke", "fire") -> "Flame"
        has("gas", "carbon", "safety", "problem", "tamper") -> "Alert"
        has("lock") -> "Lock"
        has("plug", "outlet") -> "Plug"
        has("duration") -> "Hourglass"
        has("timestamp") || kind == "date" -> "Time"
        has("sound", "volume") -> "Speaker"
        attribute != null -> "Home"
        else -> when (domain) {
            "light" -> "Bulb"
            "fan" -> "Fan"
            "lock" -> "Lock"
            "switch", "input_boolean" -> "Power"
            "media_player" -> "Speaker"
            "weather" -> "Cloud"
            "sun" -> "Brightness"
            else -> "Home"
        }
    }
}

fun HomeAssistantEntity.suggest(attribute: String? = null): HomeAssistantSuggestion {
    val value = if (attribute == null) state else attribute(attribute)?.text.orEmpty()
    val label = attribute?.replace('_', ' ')
    val title = (if (label == null) name else "$name · $label").take(80).trim().ifEmpty { entityId.take(80) }
    val lower = value.lowercase()
    val onOff = if (attribute == null) domain in OnOffDomains || lower == "on" || lower == "off"
        else lower == "true" || lower == "false"
    if (onOff) {
        val (on, off) = if (attribute == null) onOffTexts(deviceClass) else "On" to "Off"
        return HomeAssistantSuggestion(title, HomeAssistantValueKind.OnOff, range = PlotRange(0.0, 1.0), onText = on, offText = off)
    }
    val number = value.toDoubleOrNull()?.takeIf { it.isFinite() }
    val numeric = number != null || attribute == null && unit != null && value in setOf("unavailable", "unknown")
    if (!numeric) return HomeAssistantSuggestion(title, HomeAssistantValueKind.Text)
    val name = attribute?.lowercase().orEmpty()
    val suffix = when {
        attribute == null -> unit.orEmpty()
        "temperature" in name -> temperatureUnit.orEmpty()
        "humidity" in name || "battery" in name -> "%"
        else -> ""
    }.take(16)
    val decimals = (if (attribute == null) displayPrecision else null)
        ?: value.substringAfter('.', "").takeWhile(Char::isDigit).length.coerceAtMost(3)
    val kind = if (attribute == null) deviceClass else name
    val range = when {
        kind == null -> null
        "temperature" in kind -> PlotRange(-20.0, 40.0)
        "humidity" in kind || "battery" in kind || "moisture" in kind -> PlotRange(0.0, 100.0)
        else -> null
    } ?: PlotRange(0.0, 100.0).takeIf { suffix == "%" }
    return HomeAssistantSuggestion(title, HomeAssistantValueKind.Number, suffix, decimals.coerceIn(0, 6), range)
}

/** What a binary sensor's device class calls on and off (as Home Assistant's own cards word them). */
fun onOffTexts(deviceClass: String?): Pair<String, String> = when (deviceClass) {
    "door", "window", "garage_door", "opening" -> "Open" to "Closed"
    "motion", "occupancy", "presence", "sound", "vibration", "tamper" -> "Detected" to "Clear"
    "moisture" -> "Wet" to "Dry"
    "smoke", "gas", "carbon_monoxide", "safety" -> "Alarm" to "Clear"
    "problem" -> "Problem" to "OK"
    "connectivity" -> "Connected" to "Disconnected"
    "battery" -> "Low" to "Normal"
    "battery_charging" -> "Charging" to "Not charging"
    "lock" -> "Unlocked" to "Locked"
    "plug" -> "Plugged" to "Unplugged"
    "running" -> "Running" to "Stopped"
    "light" -> "Light" to "Dark"
    "update" -> "Update" to "Up to date"
    else -> "ON" to "OFF"
}

/**
 * Every English word a suggestion starts on/off texts with ([onOffTexts], attribute "On"/"Off").
 * They are seeds: the app writes them in its language when an entity is chosen; the user edits them.
 */
val SuggestedStateWords: Set<String> = setOf(
    "Open", "Closed", "Detected", "Clear", "Wet", "Dry", "Alarm", "Problem", "OK", "Connected", "Disconnected",
    "Low", "Normal", "Charging", "Not charging", "Unlocked", "Locked", "Plugged", "Unplugged", "Running",
    "Stopped", "Light", "Dark", "Update", "Up to date", "ON", "OFF", "On", "Off",
)
