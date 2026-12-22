package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AudioScaleTest {
    private val audio = PanelMetric.Audio

    @Test fun amplitudeReadsInDecibelsDownToTheSilenceFloor() {
        assertEquals(0.0, amplitudeDbfs(1.0), 1e-9)
        assertEquals(-60.0, amplitudeDbfs(.001), 1e-9)
        assertEquals(6.02, amplitudeDbfs(2.0), .01)
        assertEquals(AudioSilenceDbfs, amplitudeDbfs(0.0), 0.0)
        assertEquals(AudioSilenceDbfs, amplitudeDbfs(1e-9), 0.0)
    }

    @Test fun percentIsThePositionTheGaugeShows() {
        assertEquals(MetricUnit.Dbfs, MetricCatalog[audio].unit)
        assertEquals(listOf(null, DisplayUnit.Percent), displayUnitOptions(audio))
        val sample = MetricSample.number(-30.0, 0)
        assertEquals(.5, PanelAppearance().percentRange(audio, sample)!!.fraction(-30.0), 1e-9)
        // A lower maximum makes the meter more sensitive; a higher minimum hides quiet sound.
        val sensitive = PanelAppearance(ranges = mapOf(audio to PlotRange(-60.0, -20.0)))
        assertEquals(.75, sensitive.percentRange(audio, sample)!!.fraction(-30.0), 1e-9)
        assertEquals(0.0, PlotRange(-20.0, 0.0).fraction(-30.0), 0.0)
        // 0 dBFS is a level, not a signed zero.
        val loud = PanelAppearance(alerts = mapOf(audio to SensorAlert(above = 0.0)))
        assertFalse(loud.fillsFromZero(audio, PlotRange(-60.0, 6.0)))
        assertEquals(DisplayUnit.Percent, PanelAppearance.fresh().displayUnits[audio])
    }

    @Test fun schema43PercentLevelsBecomeDecibels() {
        val profile = PanelProfile("one", "One")
        fun old(unit: String?, min: Double, max: Double, above: Double): PanelAppearance {
            val root = Json.parseToJsonElement(ProfileCodec.export(profile)).jsonObject
            val body = root.getValue("profile").jsonObject
            val rows = body.getValue("metrics").jsonArray.map { element ->
                val row = element.jsonObject
                if (row.getValue("id").jsonPrimitive.content != "audio") row else JsonObject(row - "unit" +
                    listOfNotNull(unit?.let { "unit" to JsonPrimitive(it) }) + mapOf(
                        "range" to JsonObject(mapOf("min" to JsonPrimitive(min), "max" to JsonPrimitive(max))),
                        "alert" to JsonObject(mapOf("above" to JsonPrimitive(above)))))
            }
            return ProfileCodec.decode(JsonObject(root + mapOf("schemaVersion" to JsonPrimitive(43),
                "profile" to JsonObject(body + ("metrics" to JsonArray(rows))))).toString()).content.appearance
        }
        val percent = old(null, .1, 10.0, 100.0)
        assertEquals(DisplayUnit.Percent, percent.displayUnits[audio])
        assertEquals(PlotRange(-60.0, -20.0), percent.ranges[audio])
        assertEquals(SensorAlert(above = 0.0), percent.alerts[audio])
        assertNull(old("dbfs", .1, 10.0, 100.0).displayUnits[audio])
        // Both bounds below the floor leave no scale; the default applies.
        assertNull(old(null, 0.0, 1e-7, 0.0).ranges[audio])
    }
}
