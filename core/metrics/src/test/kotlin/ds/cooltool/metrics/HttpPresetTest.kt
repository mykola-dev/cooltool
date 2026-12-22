package ds.cooltool.metrics

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class HttpPresetTest {
    /** Recorded from api.open-meteo.com on 2026-12-05 (Fairbanks: a second below-zero reading). */
    private val recordedBelowZero = """{"latitude":64.85062,"longitude":-147.67957,"generationtime_ms":0.03159046173095703,"utc_offset_seconds":0,"timezone":"GMT","timezone_abbreviation":"GMT","elevation":155.0,"current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°C"},"current":{"time":"2026-12-05T07:15","interval":900,"temperature_2m":-9.9}}"""

    /** Recorded for the preset's own address (Kyiv) on 2026-12-05. */
    private val recordedKyiv = """{"latitude":50.423317,"longitude":30.491209,"generationtime_ms":0.061511993408203125,"utc_offset_seconds":0,"timezone":"GMT","timezone_abbreviation":"GMT","elevation":169.0,"current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°C"},"current":{"time":"2026-12-05T07:15","interval":900,"temperature_2m":-0.1}}"""

    /** The recorded shape with a positive reading, as the plan documents it. */
    private val positive = recordedKyiv.replace("-0.1}", "3.4}")

    private fun read(body: String) = CompiledRecipe(CustomPresets.KyivTemperature.recipe).evaluate(body.toByteArray())

    @Test fun kyivTemperatureReadsPositiveAndNegativeValues() {
        assertEquals(MetricValue.Number(3.4), read(positive).value)
        assertEquals(MetricValue.Number(-0.1), read(recordedKyiv).value)
        assertEquals(MetricValue.Number(-9.9), read(recordedBelowZero).value)
        assertEquals(MetricValue.Number(21.0), read(recordedKyiv.replace("-0.1}", "21}")).value)
    }

    @Test fun kyivTemperatureIgnoresTheUnitsObjectAndFailsWithoutACurrentValue() {
        // "current_units" also names temperature_2m, but with a string: it must never be taken for the reading.
        assertEquals("3.4", read(positive).extracted)
        listOf(
            """{"error":true,"reason":"Parameter 'current' is invalid."}""",
            """{"current_units":{"temperature_2m":"°C"},"current":{"time":"2026-12-05T07:15","interval":900}}""",
            """{"current_units":{"temperature_2m":"°C"}}""",
            """{"current":{"time":"2026-12-05T07:15","temperature_2m":null}}""",
            "",
        ).forEach { body ->
            val failure = try { read(body); null } catch (error: RecipeFailure) { error }
            assertNotNull(body, failure)
        }
    }

    @Test fun kyivTemperaturePresetIsAnHttpSensorOfTheDocumentedShape() {
        val preset = CustomPresets.KyivTemperature
        assertEquals("kyiv-temperature", preset.key)
        assertEquals("Kyiv temperature", preset.title)
        assertEquals("KT", preset.prefix)
        assertEquals(PlotRange(-20.0, 40.0), preset.range)
        assertEquals("Temperature", preset.icon)
        assertEquals(600_000L, preset.refreshMillis)
        assertEquals("°C", preset.recipe.suffix)
        assertEquals(1, preset.recipe.decimals)
        assertEquals(DefaultErrorText, preset.recipe.errorText)
        val sensor = preset.sensor()
        assertEquals(CustomSourceKind.Http, sensor.binding!!.kind)
        assertEquals("https://api.open-meteo.com/v1/forecast?latitude=50.45&longitude=30.52&current=temperature_2m",
            sensor.binding!!.location)
        assertTrue(CustomPresets.of("kyiv-temperature") === preset)
    }

    @Test fun anHttpSensorRefreshesOnItsOwnBetweenOneSecondAndAnHour() {
        val sensor = CustomPresets.KyivTemperature.sensor()
        val registry = SensorRegistry(listOf(sensor))
        val descriptor = registry[sensor.id]
        assertEquals(60_000L, descriptor.recommendedMillis)
        assertEquals(1_000L, descriptor.minimumMillis)
        assertEquals(3_600_000L, descriptor.maximumMillis)
        assertTrue(descriptor.independent)
        val global = SamplingSettings(globalMillis = 1_000)
        // Global (the old default) reads as 60 s for it, the other custom sensors follow the global interval.
        assertEquals(60_000L, global.requestedMillis(sensor.id, registry))
        assertEquals(60_000L, global.effectiveMillis(sensor.id, registry))
        assertEquals(60_000L, global.copy(overrides = mapOf(sensor.id to RefreshRate.Global)).effectiveMillis(sensor.id, registry))
        assertEquals(60_000L, global.copy(overrides = mapOf(sensor.id to RefreshRate.Recommended)).effectiveMillis(sensor.id, registry))
        assertEquals(1_000L, global.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(250))).effectiveMillis(sensor.id, registry))
        assertEquals(600_000L, global.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(600_000))).effectiveMillis(sensor.id, registry))
        assertEquals(MaxIntervalMillis, global.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(MaxIntervalMillis))).effectiveMillis(sensor.id, registry))
        val hourly = global.copy(overrides = mapOf(sensor.id to RefreshRate.Custom(MaxNetworkIntervalMillis)))
        assertEquals(3_600_000L, hourly.effectiveMillis(sensor.id, registry))
        val file = CustomPresets.SwapFree.sensor()
        val fileRegistry = SensorRegistry(listOf(file))
        assertFalse(fileRegistry[file.id].independent)
        assertEquals(1_000L, global.effectiveMillis(file.id, fileRegistry))
        // The same sensor switched to a local source falls back to the local maximum.
        val local = SensorRegistry(listOf(file.copy(id = sensor.id)))
        assertEquals(MaxIntervalMillis, hourly.effectiveMillis(sensor.id, local))
    }

    @Test fun refreshIntervalsStopAtTenMinutesAndNetworkOnesAtAnHour() {
        assertEquals(600_000L, MaxIntervalMillis)
        RefreshRate.Custom(600_000)
        SamplingSettings(globalMillis = 600_000)
        assertThrows(IllegalArgumentException::class.java) { RefreshRate.Custom(3_600_001) }
        assertThrows(IllegalArgumentException::class.java) { SamplingSettings(globalMillis = 600_001) }
        // The capped interval survives the local store.
        val sensor = PanelMetric.Clock
        val content = ProfileContent(PanelAppearance.fresh(),
            SamplingSettings(overrides = mapOf(sensor to RefreshRate.Custom(3_600_000))))
        val collection = ProfileCollection("one", listOf(PanelProfile("one", "One", content = content)))
        val encoded = ProfileCodec.encodeCollection(collection)
        assertEquals(RefreshRate.Custom(3_600_000), ProfileCodec.decodeCollection(encoded).active.content.sampling.selection(sensor))
        assertEquals(collection, ProfileCodec.decodeCollection(encoded))
    }

    @Test fun errorTextIsWrittenOnlyWhenItIsNotTheDefault() {
        val plain = CustomPresets.KyivTemperature.recipe
        assertFalse(CustomRecipeCodec.encode(plain).containsKey("errorText"))
        assertEquals(plain, CustomRecipeCodec.decode(CustomRecipeCodec.encode(plain)))
        val custom = plain.copy(errorText = "n/a")
        assertEquals(JsonPrimitive("n/a"), CustomRecipeCodec.encode(custom)["errorText"])
        assertEquals(custom, CustomRecipeCodec.decode(CustomRecipeCodec.encode(custom)))
        // Empty text is a choice too (show nothing), and differs from the default.
        val blank = plain.copy(errorText = "")
        assertEquals(blank, CustomRecipeCodec.decode(CustomRecipeCodec.encode(blank)))
        assertNotEquals(plain, blank)
        // A recipe stored before the field existed decodes to the default.
        val legacy = JsonObject(CustomRecipeCodec.encode(plain) - "errorText")
        assertEquals(plain, CustomRecipeCodec.decode(legacy))
        // Other kinds keep their JSON unchanged.
        assertFalse(CustomRecipeCodec.encode(CustomPresets.SwapFree.recipe).containsKey("errorText"))
        assertThrows(IllegalArgumentException::class.java) { CustomRecipe(pattern = ".", errorText = "x".repeat(MaxErrorText + 1)) }
        assertThrows(IllegalArgumentException::class.java) { CustomRecipe(pattern = ".", errorText = "a\nb") }
        CustomRecipe(pattern = ".", errorText = "x".repeat(MaxErrorText))
    }

    @Test fun httpRecipesRoundTripThroughTheCodecAndTheProfileStore() {
        val recipe = CustomRecipe(sourceKind = CustomSourceKind.Http, pattern = "(\\d+)", errorText = "offline",
            steps = listOf(RecipeStep("\\d{2}")))
        assertEquals(recipe, CustomRecipeCodec.decode(Json.parseToJsonElement(CustomRecipeCodec.encode(recipe).toString()) as JsonObject))
        val sensor = CustomSensor(title = "Web", shortLabel = "WB", unit = MetricUnit.Scalar, recipe = recipe,
            binding = CustomBinding(CustomSourceKind.Http, "https://user:p%40ss@example.com/x"))
        val content = ProfileContent().addCustomSensor(sensor)
        val collection = ProfileCollection("one", listOf(PanelProfile("one", "One", content = content)))
        val encoded = ProfileCodec.encodeCollection(collection)
        assertEquals(collection, ProfileCodec.decodeCollection(encoded))
        // An export is the user's own backup: the address comes along, credentials in it included.
        val portable = ProfileCodec.export(collection.active)
        assertTrue(portable.contains("example.com") && portable.contains("p%40ss"))
        val imported = ProfileCodec.decode(portable).content.appearance.registry.customSensors.single()
        assertEquals(sensor.binding, imported.binding)
        assertEquals(recipe, imported.recipe)
        assertEquals(CustomSourceKind.Http, CustomSourceKind.valueOf("Http"))
    }

    @Test fun errorTextBelongsToEveryCustomSensorAndIsDisplayOnly() {
        val sensor = CustomPresets.KyivTemperature.sensor()
        assertEquals("—", sensor.errorText)
        assertEquals("n/a", sensor.copy(recipe = sensor.recipe!!.copy(errorText = "n/a")).errorText)
        val file = CustomPresets.SwapFree.sensor()
        assertEquals("n/a", file.copy(recipe = file.recipe!!.copy(errorText = "n/a")).errorText)
        assertEquals("—", SensorRegistry(listOf(file)).errorText(file.id))
        assertNull(SensorRegistry(listOf(file)).errorText(PanelMetric.BatteryLevel))
        assertEquals("n/a", SensorRegistry(listOf(sensor.copy(recipe = sensor.recipe!!.copy(errorText = "n/a")))).errorText(sensor.id))
        // Changing it does not restart the read.
        assertEquals(sensor.readIdentity(), sensor.copy(recipe = sensor.recipe!!.copy(errorText = "n/a")).readIdentity())
    }

    @Test fun everyPresetIsSeededIntoNewProfiles() {
        val fresh = ProfileContent(PanelAppearance.fresh()).withCustomPresets()
        assertEquals(CustomPresets.all.map { it.title }, fresh.appearance.registry.customSensors.map { it.title })
        // The 10 min cadence of the Kyiv preset is stored with the profile.
        val kyiv = fresh.appearance.registry.customSensors.single { it.preset == "kyiv-temperature" }
        assertEquals(RefreshRate.Custom(600_000), fresh.sampling.selection(kyiv.id))
        assertEquals(PlotRange(-20.0, 40.0), fresh.appearance.ranges[kyiv.id])
        // Survives the store round trip, and the schema knows about the Http source.
        val collection = ProfileCollection("one", listOf(PanelProfile("one", "One", content = fresh)))
        assertEquals(fresh.appearance.registry, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)).active.content.appearance.registry)
    }
}
