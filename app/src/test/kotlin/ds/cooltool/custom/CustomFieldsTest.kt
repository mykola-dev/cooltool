package ds.cooltool.custom

import ds.cooltool.metrics.*
import org.junit.Assert.*
import org.junit.Test

class CustomFieldsTest {
    @Test fun newNumberFieldsStartWithZeroAndHundredAndBuildAValidRange() {
        val sensor = CustomFields.blank("Custom sensor 1")
        val style = PanelAppearance().withCustomSensorAdded(sensor)
        val fields = CustomFields.from(sensor, style.ranges[sensor.id])
        assertEquals("0", fields.minimum)
        assertEquals("100", fields.maximum)
        assertEquals(PlotRange(0.0, 100.0), fields.build().second)
        val entity = HomeAssistantEntity("sensor.counter", "Counter", "42", null, null, emptyList())
        val selected = fields.withHomeAssistant(HomeAssistantEntityRef(entity.entityId), entity)
        assertEquals("0", selected.minimum)
        assertEquals("100", selected.maximum)
        assertEquals(PlotRange(0.0, 100.0), selected.build().second)
    }

    private val sensor = CustomPresets.SwapFree.sensor()
    private val fields = CustomFields.from(sensor, null)

    @Test fun roundTripsAPresetWithoutChangingIt() {
        assertTrue(fields.errors().isEmpty())
        val (built, range) = fields.build()
        assertEquals(sensor, built)
        assertNull(range)
    }

    @Test fun reportsEachInvalidFieldSeparately() {
        assertEquals(setOf(CustomField.Steps), fields.copy(steps = listOf(StepFields("("))).errors().keys)
        assertEquals(null to ProblemKind.NoSuchGroup(), StepFields("(a)", "\$9").errors())
        assertEquals(null to ProblemKind.EnterOutput(), StepFields("a", "").errors())
        assertEquals(setOf(CustomField.Steps), fields.copy(steps = fields.steps + StepFields("")).errors().keys)
        assertEquals(setOf(CustomField.Formula), fields.copy(formula = "x/").errors().keys)
        assertEquals(setOf(CustomField.Location), fields.copy(location = "/data/secret").errors().keys)
        assertEquals(setOf(CustomField.Prefix), fields.copy(prefix = "").errors().keys)
        assertEquals(setOf(CustomField.Title), fields.copy(title = " ").errors().keys)
        assertEquals(setOf(CustomField.Decimals), fields.copy(decimals = "9").errors().keys)
        assertEquals(setOf(CustomField.Range), fields.copy(minimum = "5").errors().keys)
        assertEquals(setOf(CustomField.Range), fields.copy(minimum = "5", maximum = "1").errors().keys)
        assertThrows(IllegalArgumentException::class.java) { fields.copy(steps = listOf(StepFields("("))).build() }
    }

    @Test fun stepsShowEachOutputAndKeepThePreset() {
        assertEquals(listOf(StepFields("(?m)^SwapFree:\\s+(\\d+) kB", "\$1")), fields.steps)
        val chained = fields.copy(steps = fields.steps + StepFields("\\d{2}", "\$0")).build().first
        assertEquals(listOf(RecipeStep("\\d{2}", "\$0")), chained.recipe!!.steps)
        assertNull(chained.recipe!!.replacement)
        assertEquals(CustomPresets.SwapFree.key, chained.preset)
    }

    @Test fun blankLocationIsAnUnboundSensorAndTextIgnoresNumberFields() {
        assertNull(fields.copy(location = "").build().first.binding)
        val text = fields.copy(text = true, formula = "x/", decimals = "9", minimum = "1")
        assertTrue(text.errors().isEmpty())
        val (built, range) = text.build()
        assertEquals(MetricUnit.Text, built.unit)
        assertEquals("", built.recipe!!.formula)
        assertNull(range)
    }

    private val web = CustomFields.from(CustomPresets.KyivTemperature.sensor(), CustomPresets.KyivTemperature.range)

    @Test fun anHttpPresetRoundTripsWithoutChangingIt() {
        assertTrue(web.errors().isEmpty())
        assertEquals(CustomSourceKind.Http, web.kind)
        assertEquals("—", web.errorText)
        val (built, range) = web.build()
        assertEquals(CustomPresets.KyivTemperature.sensor(built.id), built)
        assertEquals(CustomPresets.KyivTemperature.range, range)
    }

    @Test fun addressErrorsAreShownOnTheLocationAndNeverQuoteTheAddress() {
        assertEquals(setOf(CustomField.Location), web.copy(location = "ftp://example.com").errors().keys)
        assertEquals(setOf(CustomField.Location), web.copy(location = "example.com").errors().keys)
        assertEquals(setOf(CustomField.Location), web.copy(location = "http://exa mple.com").errors().keys)
        assertEquals(setOf(CustomField.Location), web.copy(location = "https://" + "a".repeat(1100)).errors().keys)
        assertEquals("Start with http:// or https://", web.copy(location = "ftp://u:hunter2@example.com").errors()[CustomField.Location]?.english)
        assertFalse(web.copy(location = "http://u:hunter2@/").errors().getValue(CustomField.Location).english.contains("hunter2"))
        assertThrows(IllegalArgumentException::class.java) { web.copy(location = "ftp://example.com").build() }
        // An empty address is an unbound sensor, not an error; so is one that is only spaces.
        assertTrue(web.copy(location = "").errors().isEmpty())
        assertNull(web.copy(location = "").build().first.binding)
        assertTrue(web.copy(location = "   ").errors().isEmpty())
        assertNull(web.copy(location = "   ").build().first.binding)
        // Credentials are allowed over http and https; pasted spaces around the address are dropped.
        assertTrue(web.copy(location = "http://user:pass@192.168.1.5:8080/a").errors().isEmpty())
        val padded = web.copy(location = "  https://user:p%40ss@example.com/x \n".trimEnd('\n')).build().first
        assertEquals("https://user:p%40ss@example.com/x", padded.binding!!.location)
        // The address rules apply to Http only.
        assertEquals(emptySet<CustomField>(), fields.copy(location = "").errors().keys)
        assertEquals(setOf(CustomField.Location), fields.copy(location = "https://example.com").errors().keys)
    }

    @Test fun errorTextIsCheckedAndKeptForEverySourceKind() {
        assertEquals(setOf(CustomField.ErrorText), web.copy(errorText = "x".repeat(MaxErrorText + 1)).errors().keys)
        assertEquals(setOf(CustomField.ErrorText), web.copy(errorText = "a\nb").errors().keys)
        assertTrue(web.copy(errorText = "").errors().isEmpty())
        assertEquals("offline", web.copy(errorText = "offline").build().first.recipe!!.errorText)
        assertEquals("", web.copy(errorText = "").build().first.recipe!!.errorText)
        // File, Document and Process sensors have it too.
        CustomSourceKind.entries.forEach { kind ->
            val other = fields.copy(kind = kind, location = "")
            assertEquals("offline", other.copy(errorText = "offline").build().first.recipe!!.errorText)
            assertEquals(setOf(CustomField.ErrorText), other.copy(errorText = "x".repeat(MaxErrorText + 1)).errors().keys)
        }
        assertEquals(DefaultErrorText, fields.build().first.recipe!!.errorText)
        // Switching a File sensor to HTTP keeps its steps and formula and starts without an address.
        val switched = fields.copy(kind = CustomSourceKind.Http, location = "")
        assertTrue(switched.errors().isEmpty())
        assertEquals(CustomSourceKind.Http, switched.build().first.recipe!!.sourceKind)
        assertNull(switched.build().first.binding)
        // The text a saved sensor shows loads back into the field.
        val saved = web.copy(errorText = "n/a").build().first
        assertEquals("n/a", CustomFields.from(saved, null).errorText)
    }

    @Test fun aFirstNameGivesTheShortLabelAndLaterRenamesKeepIt() {
        val unnamed = CustomFields.defaultTitle(listOf("Custom sensor 1"))
        assertEquals("Custom sensor 2", unnamed)
        assertTrue(CustomFields.isDefaultTitle(unnamed))
        assertFalse(CustomFields.isDefaultTitle("My custom sensor 2"))
        val named = CustomFields.named(unnamed, fields.copy(title = "Pressure", prefix = "X"))
        assertEquals("PR", named.prefix)
        assertEquals("X", CustomFields.named("Pressure", fields.copy(title = "Humidity", prefix = "X")).prefix)
        // Emptying the name returns to the generated one and keeps the short label.
        assertEquals("PR", CustomFields.named("Pressure", named.copy(title = unnamed)).prefix)
    }

    @Test fun aChosenHomeAssistantEntityBecomesTheSourceAndValueSettings() {
        val door = HomeAssistantEntity("binary_sensor.front_door", "Front door", "off", null, "door", emptyList())
        // A named sensor keeps its name and short label; an unnamed one takes the entity's.
        assertEquals("Free swap" to "SW", fields.withHomeAssistant(HomeAssistantEntityRef(door.entityId), door).build()
            .first.let { it.title to it.shortLabel })
        val unnamed = fields.copy(title = CustomFields.defaultTitle(emptyList()))
        val (onOff, gauge) = unnamed.withHomeAssistant(HomeAssistantEntityRef(door.entityId), door).build()
        assertEquals(CustomBinding(CustomSourceKind.HomeAssistant, "binary_sensor.front_door"), onOff.binding)
        assertEquals("Front door" to "FR", onOff.title to onOff.shortLabel)
        assertEquals("Open" to "Closed", onOff.recipe!!.onText to onOff.recipe!!.offText)
        assertEquals(PlotRange(0.0, 1.0), gauge)
        assertEquals("(.+)", onOff.recipe!!.pattern)
        assertTrue(onOff.recipe!!.steps.isEmpty())
        // Reloads as on/off; a numeric attribute later takes its unit and scale.
        val loaded = CustomFields.from(onOff, gauge)
        assertTrue(loaded.onOff)
        val weather = HomeAssistantEntity("weather.home", "Home", "sunny", null, null,
            listOf(HomeAssistantAttribute("temperature", "3.2")), temperatureUnit = "°C")
        val (temperature, scale) = loaded.withHomeAssistant(HomeAssistantEntityRef("weather.home", "temperature"), weather).build()
        assertNull(temperature.recipe!!.onText)
        assertEquals("°C", temperature.recipe!!.suffix)
        assertEquals(MetricUnit.Scalar, temperature.unit)
        assertEquals("weather.home/temperature", temperature.binding!!.location)
        assertEquals(PlotRange(-20.0, 40.0), scale)
        assertEquals(setOf(CustomField.OnText), loaded.copy(onText = "").errors().keys)
        assertEquals(setOf(CustomField.Location), loaded.copy(location = "nope").errors().keys)
    }
}
