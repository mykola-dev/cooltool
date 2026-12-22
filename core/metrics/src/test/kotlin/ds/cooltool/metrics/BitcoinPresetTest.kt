package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class BitcoinPresetTest {
    private val preset = CustomPresets.BitcoinUsd
    private fun body(price: String) =
        """{"error":[],"result":{"XXBTZUSD":{"a":["90000","1","1"],"c":["$price","0.002"],"o":"10000"}}}"""
    private fun value(source: String) = CompiledRecipe(preset.recipe).evaluate(source.toByteArray()).value

    @Test fun regexOnlyRecipeReadsLastTradeAndTruncatesWholeThousands() {
        assertEquals(CustomValueKind.Text, preset.recipe.valueKind)
        assertTrue(preset.recipe.formula.isEmpty())
        mapOf("45000.00000" to "45k", "45999.99000" to "45k", "46762.70000" to "46k",
            "99999.99" to "99k", "100000" to "100k", "1000000.123" to "1000k", "999.9" to "0k").forEach { (price, expected) ->
            assertEquals(price, MetricValue.Label(expected), value(body(price)))
        }
        assertEquals(MetricValue.Label("46k"), value(body("46762.7").replace(":", " : ").replace(",", ",\n")))
    }

    @Test fun errorOtherPairNullAndMalformedResponsesFailWithoutInventedPrice() {
        listOf("", """{"error":["EGeneral:Invalid arguments"]}""",
            body("45000").replace("XXBTZUSD", "XXBTZEUR"), body("invalid"), body("-45"),
            body("45000").replace("\"45000\"", "null"), body("4.5e4")).forEach { source ->
            assertThrows(RecipeFailure::class.java) { value(source) }
        }
    }

    @Test fun presetSeedsOnTheNetworkIntervalOutsidePanelAndSurvivesLocalProfiles() {
        assertEquals("bitcoin-usd", preset.key)
        val before = ProfileContent(PanelAppearance.fresh())
        val seeded = before.withCustomPresets(listOf(CustomPresets.BitcoinUsd))
        val sensor = seeded.appearance.registry.customSensors.single()
        assertEquals(CustomSourceKind.Http, sensor.recipe!!.sourceKind)
        assertEquals(CustomSourceKind.Http, sensor.binding!!.kind)
        assertEquals("https://api.kraken.com/0/public/Ticker?pair=XBTUSD", sensor.binding!!.location)
        assertEquals(60_000L, seeded.sampling.effectiveMillis(sensor.id, seeded.appearance.registry))
        assertFalse(sensor.id in seeded.appearance.requestedMetrics)
        assertFalse(sensor.id in seeded.appearance.disabledMetrics)
        val profile = PanelProfile("one", "One", content = seeded)
        assertEquals(seeded, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(
            ProfileCollection(profile.id, listOf(profile)))).active.content)
        val imported = ProfileCodec.decode(ProfileCodec.export(profile)).content
        assertEquals(preset.recipe, imported.appearance.registry.customSensors.single().recipe)
        assertEquals(sensor.binding, imported.appearance.registry.customSensors.single().binding)
        assertFalse(sensor.id in imported.appearance.requestedMetrics)
    }
}
