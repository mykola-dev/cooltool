package ds.cooltool.metrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class HomeAssistantTest {
    private val states = """
        [
          {"entity_id":"sensor.living_room_temperature","state":"23.4","attributes":{"unit_of_measurement":"°C",
            "device_class":"temperature","friendly_name":"Living room temperature","state_class":"measurement"}},
          {"entity_id":"binary_sensor.front_door","state":"off","attributes":{"device_class":"door","friendly_name":"Front door"}},
          {"entity_id":"climate.bedroom","state":"heat","attributes":{"current_temperature":21.5,"temperature":22,
            "hvac_modes":["off","heat"],"friendly_name":"Bedroom thermostat","supported_features":385}},
          {"entity_id":"weather.home","state":"sunny","attributes":{"temperature":3.2,"temperature_unit":"°C","humidity":81,
            "forecast":{"a":1},"friendly_name":"Home"}},
          {"entity_id":"sensor.power","state":"unavailable","attributes":{"unit_of_measurement":"W","device_class":"power",
            "display_precision":0,"friendly_name":"Power"}},
          {"entity_id":"switch.kettle","state":"on","attributes":{"friendly_name":"Kettle","child_lock":false}},
          {"entity_id":"Bad.Id","state":"1","attributes":{}},
          {"state":"no id"},
          "not an object"
        ]
    """.trimIndent()

    private val entities = HomeAssistantStates.parseList(states)
    private fun entity(id: String) = entities.single { it.entityId == id }

    @Test fun entityReferencesStoreTheStateOrOneAttribute() {
        assertEquals(HomeAssistantEntityRef("sensor.x"), HomeAssistantEntityRef.parse("sensor.x"))
        assertEquals(HomeAssistantEntityRef("weather.home", "wind/gust"), HomeAssistantEntityRef.parse("weather.home/wind/gust"))
        assertEquals("climate.bedroom/current_temperature", HomeAssistantEntityRef("climate.bedroom", "current_temperature").location)
        listOf("", "sensor", "Sensor.x", "sensor.", ".x", "sensor.x y", "sensor.x/", "../api").forEach {
            assertNull(it, HomeAssistantEntityRef.parse(it))
        }
        assertTrue(CustomBinding(CustomSourceKind.HomeAssistant, "climate.bedroom/temperature").location.isNotEmpty())
        assertThrows(IllegalArgumentException::class.java) { CustomBinding(CustomSourceKind.HomeAssistant, "http://x") }
    }

    @Test fun serverAddressAndTokenAreCheckedWithoutQuotingThem() {
        assertNull(HomeAssistantServer.addressProblem("http://192.168.1.10:8123/"))
        assertNull(HomeAssistantServer.addressProblem("https://ha.example.com/proxy"))
        assertNotNull(HomeAssistantServer.addressProblem(""))
        assertNotNull(HomeAssistantServer.addressProblem("192.168.1.10:8123"))
        assertNotNull(HomeAssistantServer.addressProblem("http://u:p@ha.local:8123"))
        assertNotNull(HomeAssistantServer.addressProblem("http://ha.local:8123/?x=1"))
        assertEquals("http://ha.local:8123/api/states/sensor.x", HomeAssistantServer.entityUrl(" http://ha.local:8123/ ", "sensor.x"))
        assertEquals("http://ha.local:8123/api/", HomeAssistantServer.apiUrl("http://ha.local:8123"))
        assertNull(HomeAssistantServer.tokenProblem("eyJhbGciOiJIUzI1NiJ9.e30.abc_-"))
        assertNotNull(HomeAssistantServer.tokenProblem(" "))
        assertNotNull(HomeAssistantServer.tokenProblem("two words"))
        assertEquals("Bearer abc", HomeAssistantServer.authorization(" abc\n"))
    }

    @Test fun stateListsKeepValidEntitiesSortedWithSingleValuedAttributes() {
        assertEquals(listOf("Bedroom thermostat", "Front door", "Home", "Kettle", "Living room temperature", "Power"),
            entities.map { it.name })
        val climate = entity("climate.bedroom")
        // Lists, objects and metadata are not readable values.
        assertEquals(listOf("current_temperature" to "21.5", "temperature" to "22"), climate.attributes.map { it.name to it.text })
        assertEquals(listOf("temperature", "humidity"), entity("weather.home").attributes.map { it.name }.filter { it != "temperature_unit" })
        assertEquals("°C", entity("weather.home").temperatureUnit)
        assertEquals("false", entity("switch.kettle").attribute("child_lock")?.text)
        assertEquals(0, entity("sensor.power").displayPrecision)
        assertThrows(HomeAssistantFailure::class.java) { HomeAssistantStates.parseList("{}") }
        assertThrows(HomeAssistantFailure::class.java) { HomeAssistantStates.parseList("<html>") }
        assertEquals("sensor.x", HomeAssistantStates.parseEntity("""{"entity_id":"sensor.x","state":"1"}""").name)
    }

    @Test fun valuesAreTheStateOrAttributeAndNeverAFabricatedZero() {
        assertEquals("23.4", HomeAssistantStates.value(entity("sensor.living_room_temperature"), HomeAssistantEntityRef("sensor.living_room_temperature")))
        assertEquals("21.5", HomeAssistantStates.value(entity("climate.bedroom"), HomeAssistantEntityRef("climate.bedroom", "current_temperature")))
        fun brief(block: () -> Unit) = try { block(); null } catch (error: HomeAssistantFailure) { error.brief }
        assertEquals(Brief.Offline, brief { HomeAssistantStates.value(entity("sensor.power"), HomeAssistantEntityRef("sensor.power")) })
        val unknown = entity("sensor.power").copy(state = "unknown")
        assertEquals(Brief.NoData, brief { HomeAssistantStates.value(unknown, HomeAssistantEntityRef("sensor.power")) })
        assertEquals(Brief.NoData, brief { HomeAssistantStates.value(entity("climate.bedroom"), HomeAssistantEntityRef("climate.bedroom", "hvac_modes")) })
    }

    @Test fun searchMatchesNamesIdsAndAttributeNames() {
        fun ids(query: String) = entities.search(query).map { it.entity.entityId }
        assertEquals(entities.size, ids("").size)
        assertEquals(listOf("binary_sensor.front_door"), ids("front DOOR"))
        assertEquals(listOf("binary_sensor.front_door"), ids("binary_sensor"))
        // An attribute named like the query brings its entity and opens the branch to it.
        val temperature = entities.search("temperature")
        assertEquals(listOf("climate.bedroom", "weather.home", "sensor.living_room_temperature"), temperature.map { it.entity.entityId })
        assertEquals(listOf("current_temperature", "temperature"), temperature[0].matchedAttributes.map { it.name })
        assertEquals(emptyList<HomeAssistantAttribute>(), temperature[2].matchedAttributes)
        assertEquals(listOf("current_temperature"), entities.search("bedroom current").single().matchedAttributes.map { it.name })
    }

    @Test fun suggestionsTakeUnitsScalesAndOnOffWordsFromTheServer() {
        assertEquals(HomeAssistantSuggestion("Living room temperature", HomeAssistantValueKind.Number, "°C", 1, PlotRange(-20.0, 40.0)),
            entity("sensor.living_room_temperature").suggest())
        assertEquals(HomeAssistantSuggestion("Front door", HomeAssistantValueKind.OnOff, range = PlotRange(0.0, 1.0),
            onText = "Open", offText = "Closed"), entity("binary_sensor.front_door").suggest())
        assertEquals("ON" to "OFF", entity("switch.kettle").suggest().let { it.onText to it.offText })
        assertEquals(HomeAssistantValueKind.Text, entity("climate.bedroom").suggest().kind)
        assertEquals(HomeAssistantSuggestion("Home · temperature", HomeAssistantValueKind.Number, "°C", 1, PlotRange(-20.0, 40.0)),
            entity("weather.home").suggest("temperature"))
        assertEquals(HomeAssistantSuggestion("Home · humidity", HomeAssistantValueKind.Number, "%", 0, PlotRange(0.0, 100.0)),
            entity("weather.home").suggest("humidity"))
        assertEquals(HomeAssistantValueKind.OnOff, entity("switch.kettle").suggest("child_lock").kind)
        // Unavailable right now: still a number with its unit and precision.
        assertEquals(HomeAssistantSuggestion("Power", HomeAssistantValueKind.Number, "W", 0), entity("sensor.power").suggest())
    }

    @Test fun everySuggestedOnOffWordIsListedForTranslation() {
        val classes = listOf(null, "door", "window", "garage_door", "opening", "motion", "occupancy", "presence",
            "sound", "vibration", "tamper", "moisture", "smoke", "gas", "carbon_monoxide", "safety", "problem",
            "connectivity", "battery", "battery_charging", "lock", "plug", "running", "light", "update", "heat")
        val words = classes.flatMap { onOffTexts(it).toList() } + listOf("On", "Off")
        assertTrue((words - SuggestedStateWords).toString(), SuggestedStateWords.containsAll(words))
    }

    @Test fun onOffRecipesFillOrEmptyTheGaugeAndShowTheirWords() {
        val recipe = CustomRecipe(CustomSourceKind.HomeAssistant, pattern = "(.+)", onText = "Open", offText = "Closed")
        val compiled = CompiledRecipe(recipe)
        assertEquals(MetricValue.Number(1.0), compiled.evaluate("on".toByteArray()).value)
        assertEquals(MetricValue.Number(0.0), compiled.evaluate("OFF".toByteArray()).value)
        assertEquals(MetricValue.Number(1.0), compiled.evaluate("true".toByteArray()).value)
        val failure = assertThrows(RecipeFailure::class.java) { compiled.evaluate("unavailable".toByteArray()) }
        assertEquals(Brief.BadData, failure.brief)
        assertEquals("Open", recipe.stateText(1.0))
        assertEquals("Closed", recipe.stateText(0.0))
        assertNull(CustomRecipe(pattern = "x").stateText(1.0))
        assertThrows(IllegalArgumentException::class.java) { CustomRecipe(pattern = "x", onText = "On") }
        assertThrows(IllegalArgumentException::class.java) { CustomRecipe(pattern = "x", onText = "", offText = "Off") }
        assertThrows(IllegalArgumentException::class.java) {
            CustomRecipe(pattern = "x", valueKind = CustomValueKind.Text, decimals = 0, onText = "On", offText = "Off")
        }
        assertEquals(recipe, CustomRecipeCodec.decode(Json.parseToJsonElement(CustomRecipeCodec.encode(recipe).toString()) as JsonObject))
    }

    @Test fun homeAssistantSensorsExportTheirEntityAtSchema35() {
        val recipe = CustomRecipe(CustomSourceKind.HomeAssistant, pattern = "(.+)", suffix = "°C")
        val sensor = CustomSensor(title = "Bedroom", shortLabel = "BE", unit = MetricUnit.Scalar, recipe = recipe,
            binding = CustomBinding(CustomSourceKind.HomeAssistant, "climate.bedroom/current_temperature"))
        val content = ProfileContent().addCustomSensor(sensor)
        val collection = ProfileCollection("one", listOf(PanelProfile("one", "One", content = content)))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val portable = ProfileCodec.export(collection.active)
        val imported = ProfileCodec.decode(portable).content
        assertEquals(sensor.binding, imported.appearance.registry.customSensors.single().binding)
        assertFalse(imported.appearance.requestedMetrics.any { it.isCustom })
        assertEquals(60_000, sensor.descriptor().recommendedMillis)
        assertTrue(sensor.descriptor().independent)
    }

    @Test fun iconsFollowTheAttributeThenTheDeviceClassThenTheDomain() {
        fun entity(id: String, deviceClass: String? = null) =
            HomeAssistantEntity(id, "X", "1", null, deviceClass, listOf(HomeAssistantAttribute("current_temperature", "21")))
        assertEquals("Temperature", entity("climate.room").suggestIcon("current_temperature"))
        assertEquals("Droplet", entity("sensor.h", "humidity").suggestIcon())
        assertEquals("Bulb", entity("light.desk").suggestIcon())
        assertEquals("Home", entity("binary_sensor.u", "update").suggestIcon())
        assertEquals("Home", entity("sensor.unknown").suggestIcon())
    }
}
