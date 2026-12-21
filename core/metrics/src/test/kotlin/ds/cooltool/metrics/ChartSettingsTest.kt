package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ChartSettingsTest {
    private val cpu = PanelMetric.CpuSystem.chartSource()
    private val ram = PanelMetric.MemoryAvailable.chartSource()
    private val choice = ChartSettings(15, 5_000, .5f)

    @Test fun removingDisablingAndReplacingPreserveSourceChoicesAndSlotWeight() {
        val style = PanelAppearance().withChartAdded(cpu).withChartSettings(cpu, choice)
        val removed = style.withChartRemoved(0)
        assertEquals(choice, removed.chartSettings(cpu))
        assertEquals(15, removed.withChartAdded(cpu).chartOpacity(cpu))
        val disabled = style.withSensorEnabled(PanelMetric.CpuSystem, false)
        assertEquals(choice, disabled.chartSettings(cpu))
        val slot = style.copy(charts = style.charts.map { it.copy(weight = 731) })
        val replaced = slot.withChartSource(0, ram)
        assertEquals(731, replaced.charts.single().weight)
        assertEquals(replaced.chartOpacityPercent, replaced.chartOpacity(ram))
        assertEquals(choice, replaced.chartSettings(cpu))
        assertEquals(15, replaced.withChartSource(0, cpu).chartOpacity(cpu))
        assertThrows(IllegalArgumentException::class.java) { style.withChartAdded(cpu) }
    }

    @Test fun globalAndResetStayDynamicAcrossReaddingAndRoundTrips() {
        val style = PanelAppearance(chartMillis = 2_000, chartBarWidthDp = 4f)
            .withChartAdded(cpu).withChartSettings(cpu, choice).withChartRemoved(0)
        val profile = PanelProfile("one", "One", content = ProfileContent(style))
        assertEquals(style, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
        val collection = ProfileCollection("one", listOf(profile))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        assertEquals(style, ProfileCodec.decodeBackup(ProfileCodec.exportBackup(collection, AppSettings())).profiles.single().content.appearance)
        val reset = style.withChartSettings(cpu, ChartSettings()).withChartAdded(cpu)
        assertEquals(DefaultChartOpacityPercent, reset.chartOpacity(cpu))
        assertEquals(2_000L, reset.chartInterval(PanelMetric.CpuSystem))
        assertEquals(4f, reset.chartBarWidth(cpu))
        assertEquals(9_000L, reset.copy(chartMillis = 9_000).chartInterval(PanelMetric.CpuSystem))
    }

    @Test fun schema40LocalPortableAndBackupRetainAlphaAndEnableAudioForAnExistingSpectrum() {
        val style = PanelAppearance().withChartAdded(ChartSource.Equalizer)
        val profile = PanelProfile("one", "One", content = ProfileContent(style))
        val collection = ProfileCollection("one", listOf(profile))
        fun old(text: String): String {
            val root = Json.parseToJsonElement(text).jsonObject
            fun row(row: JsonObject) = JsonObject(row + mapOf(
                "metrics" to JsonArray(row.getValue("metrics").jsonArray.filter { it.jsonObject["id"]?.jsonPrimitive?.content != "audio" }),
                "appearance" to JsonObject(row.getValue("appearance").jsonObject - "chartSettings" - "audioLevelMode" -
                    "audioLevelDecayMillis" - "chartOpacityPercent" + ("charts" to JsonArray(listOf(JsonObject(mapOf(
                    "source" to JsonPrimitive("equalizer"), "color" to JsonPrimitive(0x00123456L)))))))))
            return JsonObject(root.toMutableMap().also {
                it["schemaVersion"] = JsonPrimitive(40)
                root["profile"]?.let { p -> it["profile"] = row(p.jsonObject) }
                root["profiles"]?.let { ps -> it["profiles"] = JsonArray(ps.jsonArray.map { p -> row(p.jsonObject) }) }
            }).toString()
        }
        val styles = listOf(ProfileCodec.decode(old(ProfileCodec.export(profile))).content.appearance,
            ProfileCodec.decodeCollection(old(ProfileCodec.encodeCollection(collection))).active.content.appearance,
            ProfileCodec.decodeBackup(old(ProfileCodec.exportBackup(collection, AppSettings()))).profiles.single().content.appearance)
        styles.forEach {
            assertEquals(0, it.chartOpacity(ChartSource.Equalizer))
            assertEquals(DefaultChartOpacityPercent, it.chartOpacityPercent)
            assertTrue(it.hasEqualizer)
            assertEquals(0, it.withChartRemoved(0).withChartAdded(ChartSource.Equalizer).chartOpacity(ChartSource.Equalizer))
        }
    }

    @Test fun schema41ColorsBecomeOpacityAndTheLaneColorWins() {
        val profile = PanelProfile("one", "One", content = ProfileContent(PanelAppearance().withChartAdded(cpu)))
        val collection = ProfileCollection("one", listOf(profile))
        val root = Json.parseToJsonElement(ProfileCodec.encodeCollection(collection)).jsonObject
        val row = root.getValue("profiles").jsonArray.single().jsonObject
        val visual = row.getValue("appearance").jsonObject - "chartOpacityPercent" + mapOf(
            "charts" to JsonArray(listOf(JsonObject(mapOf("source" to JsonPrimitive("cpu_system"), "color" to JsonPrimitive(0xCC00B0FFL))))),
            "chartSettings" to JsonArray(listOf(
                JsonObject(mapOf("source" to JsonPrimitive("cpu_system"), "color" to JsonPrimitive(0x10FFFFFFL), "intervalMillis" to JsonPrimitive(5_000))),
                JsonObject(mapOf("source" to JsonPrimitive("memory_available"), "color" to JsonPrimitive(0x99FF0000L))))))
        val old = JsonObject(root + mapOf("schemaVersion" to JsonPrimitive(41),
            "profiles" to JsonArray(listOf(JsonObject(row + ("appearance" to JsonObject(visual))))))).toString()
        val style = ProfileCodec.decodeCollection(old).active.content.appearance
        assertEquals(listOf(ChartLane(cpu)), style.charts)
        assertEquals(ChartSettings(80, 5_000), style.chartSettings(cpu))
        // 0x99 is the old default: it follows the global opacity.
        assertEquals(ChartSettings(), style.chartSettings(ram))
        assertEquals(DefaultChartOpacityPercent, style.chartOpacityPercent)
    }

    @Test fun rememberedCustomSettingsRemapOnRestoreAndDisappearOnTextOrDeletion() {
        val sensor = CustomSensor(title = "Example", shortLabel = "X", unit = MetricUnit.Percent)
        val source = sensor.id.chartSource()
        val style = PanelAppearance().withCustomSensorAdded(sensor).withChartSettings(source, choice)
        val restored = ProfileContent(style).withFreshCustomIds().appearance
        val id = restored.registry.customSensors.single().id
        assertNotEquals(sensor.id, id)
        assertEquals(choice, restored.chartSettings(id.chartSource()))
        assertTrue(style.withoutCustomSensor(sensor.id).chartSettings.isEmpty())
        assertTrue(style.withCustomDefinition(sensor.copy(unit = MetricUnit.Text), null).chartSettings.isEmpty())
    }

    @Test fun malformedRememberedValuesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ChartSettings(intervalMillis = 249) }
        assertThrows(IllegalArgumentException::class.java) { ChartSettings(barWidthDp = .25f) }
        assertThrows(IllegalArgumentException::class.java) { ChartSettings(opacityPercent = 101) }
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(chartOpacityPercent = -1) }
        assertThrows(IllegalArgumentException::class.java) { ChartSource.History(PanelMetric.Audio) }
    }
}
