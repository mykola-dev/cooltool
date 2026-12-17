package ds.cooltool.metrics

import java.io.ByteArrayInputStream
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ProfileTest {
    // The 280 dp width older schemas require; the default is Auto (schema 5).
    private val first = PanelProfile("first", "Everyday", content = ProfileContent(PanelAppearance(widthDp = 280)))
    private val initial = ProfileCollection(first.id, listOf(first))

    @Test fun switchDuplicateAndDeleteAreWholeConfigurationOperations() {
        val content = ProfileContent(
            PanelAppearance(visibleMetrics = setOf(PanelMetric.BatteryCurrent), gaugeWidthDp = 31f,
                palette = PanelPalette(sensors = mapOf(PanelMetric.BatteryCurrent to SensorPalette(text = 0xFF123456L)))),
            SamplingSettings(globalMillis = 750, clockPattern = "HH:mm"),
            PanelPositions(PanelPosition.of(0.25, 0.75), PanelPosition.of(0.8, 0.2)),
        )
        val two = initial.add("Charging", content, "charging")
        assertEquals(first, two.active)
        val selected = two.select("charging")
        assertEquals(content, selected.active.content)
        val duplicate = selected.add("Charging copy", selected.active.content, "copy")
        val changed = duplicate.edit("charging", 0) { it.copy(appearance = it.appearance.copy(textSp = 20f)) }
        assertEquals(content, changed.profiles.first { it.id == "copy" }.content)
        val removed = changed.delete("charging", "first")
        assertEquals(first, removed.active)
        assertEquals(2, removed.profiles.size)
    }

    @Test fun lastProfileAndMissingSuccessorCannotBeDeleted() {
        assertThrows(IllegalArgumentException::class.java) { initial.delete("first", null) }
        val two = initial.add("Second", ProfileContent(), "second")
        assertThrows(IllegalArgumentException::class.java) { two.delete("first", null) }
        assertThrows(IllegalArgumentException::class.java) { two.delete("first", "first") }
    }

    @Test fun staleRevisionOrProfileNeverOverwritesAnotherProfile() {
        val changed = initial.rename("first", "Renamed")
        assertThrows(ProfileConflict::class.java) { changed.edit("first", 0) { ProfileContent() } }
        val switched = initial.add("Second", ProfileContent(), "second").select("second")
        assertThrows(ProfileConflict::class.java) { switched.edit("first", 0) { ProfileContent() } }
        assertEquals(first.content, switched.profiles.first { it.id == "first" }.content)
    }

    @Test fun namesAreBoundedAndIdsAreNotDisplayNames() {
        val renamed = initial.rename("first", "  Travel  ")
        assertEquals("Travel", renamed.active.name)
        assertEquals("first", renamed.activeId)
        listOf("", " ", "x".repeat(81), "line\nbreak").forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { initial.rename("first", name) }
        }
        assertThrows(IllegalArgumentException::class.java) { initial.add("Same ID", ProfileContent(), "first") }
    }

    @Test fun everyCurrentSettingRoundTripsInLocalStorage() {
        val metrics = PanelMetric.entries.toList()
        val content = ProfileContent(
            PanelAppearance(visibleMetrics = setOf(PanelMetric.MemoryAvailable), textSp = 19f,
                widthDp = 341, order = metrics.reversed(),
                gauges = setOf(PanelMetric.BatteryCurrent), charts = listOf(ChartLane(ChartSource.History(PanelMetric.MemoryAvailable), 0x66123456L, 150),
                    ChartLane(ChartSource.Equalizer, weight = 50)), chartGapDp = 2.5f,
                ranges = mapOf(PanelMetric.BatteryCurrent to PlotRange(-800.0, 1500.0)),
                gaugeHeightDp = 77, gaugeWidthDp = 41f,
                palette = PanelPalette(text = 0xFF010203L, alert = 0xFF040506L, background = 0x80000000L,
                    sensors = mapOf(PanelMetric.MemoryAvailable to SensorPalette(text = 0xFF123456L),
                        PanelMetric.BatteryCurrent to SensorPalette(0xFFFEDCBAL, 0xFF654321L))),
                minimumHeightDp = 90, textBlockPaddingDp = 3, textBlockVerticalPaddingDp = 5),
            SamplingSettings(1250, metrics.associateWith { RefreshRate.Custom(5000) },
                "policy4", "external2", "h:mm a"),
            PanelPositions(PanelPosition.of(0.1, 0.9), PanelPosition.of(0.3, 0.7)),
        )
        val value = initial.add("Custom", content, "custom").select("custom")
        assertEquals(value, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(value)))
    }

    @Test fun portableExportOmitsIdentityRevisionAndVolumeBinding() {
        val profile = first.copy(revision = 42, content = ProfileContent(sampling = SamplingSettings(storageVolume = "external3")))
        val document = ProfileCodec.export(profile)
        val obj = Json.parseToJsonElement(document).jsonObject.getValue("profile").jsonObject
        assertFalse("id" in obj)
        assertFalse("revision" in obj)
        assertFalse(document.contains("external3"))
        val imported = ProfileCodec.read(ByteArrayInputStream(document.toByteArray()))
        assertEquals("Everyday", imported.name)
        assertEquals("internal", imported.content.sampling.storageVolume)
        assertEquals(profile.content.appearance, imported.content.appearance)
        val crafted = document.replace("\"storageVolume\": \"internal\"", "\"storageVolume\": \"external9\"")
        assertEquals("internal", ProfileCodec.decode(crafted).content.sampling.storageVolume)
    }

    @Test fun rowsOfUnknownSensorsAreLeftOutWithoutAcquisitionDemand() {
        val unknown = buildJsonObject { put("id", "future_sensor"); put("label", true); put("futureOption", "x") }
        val root = Json.parseToJsonElement(ProfileCodec.export(first)).jsonObject
        val profile = root.getValue("profile").jsonObject
        val appearance = JsonObject(profile.getValue("appearance").jsonObject + ("charts" to JsonArray(listOf(buildJsonObject { put("source", "future_sensor") }))))
        val rows = JsonArray(profile.getValue("metrics").jsonArray + unknown)
        val document = JsonObject(root + ("profile" to JsonObject(profile + ("appearance" to appearance) + ("metrics" to rows))))
        val imported = ProfileCodec.decode(document.toString())
        assertNull(imported.content.appearance.historyMetrics.firstOrNull())
        assertEquals(first.content, imported.content)
        assertFalse(ProfileCodec.export(first.copy(content = imported.content)).contains("future_sensor"))
    }

    @Test fun usedPartIsTotalMinusFreeAndNeverGuessed() {
        val ram = MetricSample.number(256.0, 0)
        assertEquals(MetricValue.Number(768.0), ram.copy(capacity = 1024.0).shownAs(PanelMetric.MemoryAvailable, AmountShown.Used).value)
        val missing = ram.shownAs(PanelMetric.MemoryAvailable, AmountShown.Used)
        assertNull(missing.value)
        assertEquals(SampleState.Waiting, missing.state)
        assertEquals(MetricValue.Number(70.0), MetricSample.number(30.0, 0).shownAs(PanelMetric.CpuHeadroom, AmountShown.Used).value)
        assertEquals(ram, ram.shownAs(PanelMetric.MemoryAvailable, AmountShown.Free))
        assertThrows(IllegalArgumentException::class.java) {
            PanelAppearance(amounts = mapOf(PanelMetric.BatteryLevel to AmountShown.Used))
        }
    }

    @Test fun invalidAndFutureDocumentsAreRejectedWithoutFallback() {
        val document = ProfileCodec.export(first)
        val invalid = listOf(
            document.replace(Regex(""""schemaVersion": [0-9]+"""), "\"schemaVersion\": ${ProfileCodec.CurrentVersion + 1}"),
            document.take(document.length / 2),
            document.replace("\"widthDp\": 280", "\"widthDp\": 601"),
            document.replace("\"globalMillis\": 2000", "\"globalMillis\": 1"),
            document.replace("\"x\": 0.5", "\"x\": 2.0"),
            document.replace("\"textSp\": 12", "\"textSp\": \"12\""),
            document.replace("\"gaugeWidthDp\": null", "\"gaugeWidthDp\": 999999999999"),
        )
        invalid.forEachIndexed { index, value ->
            assertNotEquals(document, value)
            assertThrows("$index", RuntimeException::class.java) { ProfileCodec.decode(value) }
        }
    }

    @Test fun byteDepthAndDuplicateRowLimitsAreEnforced() {
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.read(ByteArrayInputStream(ByteArray(ProfileCodec.MaxBytes + 1) { ' '.code.toByte() }))
        }
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.decode("[".repeat(17) + "]".repeat(17)) }
        val root = Json.parseToJsonElement(ProfileCodec.export(first)).jsonObject
        val profile = root.getValue("profile").jsonObject
        val rows = profile.getValue("metrics").jsonArray
        val duplicate = JsonObject(root + ("profile" to JsonObject(profile + ("metrics" to JsonArray(rows + rows.first())))))
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.decode(duplicate.toString()) }
        assertThrows(IllegalArgumentException::class.java) {
            val version = "\"schemaVersion\": ${ProfileCodec.CurrentVersion}"
            val document = ProfileCodec.export(first)
            assertTrue(version in document)
            ProfileCodec.decode(document.replace(version, "$version, $version"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decode(ProfileCodec.export(first).replace("Everyday", "x".repeat(1025)))
        }
    }

    @Test fun processIntervalRoundTripsLocallyAndPortably() {
        val value = first.copy(content = ProfileContent(sampling = SamplingSettings(processMillis = 45_000)))
        val document = ProfileCodec.export(value)
        assertEquals(45_000, ProfileCodec.decode(document).content.sampling.processMillis)
        val local = ProfileCodec.encodeCollection(ProfileCollection("first", listOf(value)))
        assertEquals(45_000, ProfileCodec.decodeCollection(local).profiles.single().content.sampling.processMillis)
        assertEquals(10_000, ProfileCodec.decode(ProfileCodec.export(first)).content.sampling.processMillis)
    }
}
