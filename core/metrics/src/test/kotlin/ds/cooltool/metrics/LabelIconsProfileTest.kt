package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class LabelIconsProfileTest {
    private val battery = PanelMetric.BatteryLevel
    private val charging = PanelMetric.BatteryStatus

    @Test fun iconsColorsCaptionsAndSpacingRoundTrip() {
        listOf(
            PanelAppearance(sensorIcons = mapOf(battery to "Cpu", PanelMetric.Clock to NoIcon)),
            PanelAppearance(gaugeCaption = GaugeCaption.Icon, textSpacingDp = 0),
            PanelAppearance(palette = PanelPalette(alert = 0L, sensors = mapOf(charging to SensorPalette(text = 1L)))),
            PanelAppearance(readingTemplates = mapOf(battery to "{label}:{value}{units}")),
            PanelAppearance(shortLabels = mapOf(battery to "Bat", charging to "⚡")),
            PanelAppearance(gaugePlacement = GaugePlacement.Top),
        ).forEach { appearance ->
            val profile = PanelProfile("icons", "Icons", content = ProfileContent(appearance))
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
            val document = ProfileCodec.export(profile)
            assertEquals(profile.content, ProfileCodec.decode(document).content)
        }
    }

    @Test fun textSensorsHaveOneColorAndScalesThroughZeroColorBySign() {
        val base = PanelAppearance(palette = PanelPalette(text = 0xFF111111L, alert = 0xFF333333L))
        // Fixed-value sensors such as charging status have one color whatever the value.
        assertEquals(SensorAlert(), base.alert(charging))
        assertEquals(0xFF111111L, base.sensorArgb(charging, MetricSample.label("Charging", 1, positive = true)))
        assertEquals(0xFF111111L, base.sensorArgb(charging, MetricSample.label("Full", 1, positive = false)))
        val current = PanelMetric.BatteryCurrent
        val signed = base.withAlert(current, SensorAlert(below = 0.0))
        assertTrue(signed.fillsFromZero(current, PlotRange(-2000.0, 2000.0)))
        assertEquals(0xFF333333L, signed.sensorArgb(current, MetricSample.number(-500.0, 1)))
        assertEquals(0xFF111111L, signed.sensorArgb(current, MetricSample.number(500.0, 1)))
        assertEquals(base, signed.withAlert(current, SensorAlert()))
    }

    @Test fun shortLabelsHoldOneToThreeCharactersAndClampWhileTyping() {
        listOf("B", "Bat", "°C", "⚡", "😀😀😀").forEach { assertTrue(it, ShortLabel.isValid(it)) }
        listOf("", " ", " B", "B ", "Batt", "A\u000AB").forEach { assertFalse(it, ShortLabel.isValid(it)) }
        assertEquals("Bat", ShortLabel.clamp("Battery"))
        assertEquals("😀😀😀", ShortLabel.clamp("😀😀😀😀"))
        assertEquals("AB", ShortLabel.clamp("A\u000AB"))
        assertThrows(IllegalArgumentException::class.java) { PanelAppearance(shortLabels = mapOf(battery to "Long")) }
        val labelled = PanelAppearance().withShortLabel(battery, "Bat", "B")
        assertEquals(mapOf(battery to "Bat"), labelled.shortLabels)
        assertTrue(labelled.withShortLabel(battery, "B", "B").shortLabels.isEmpty())
        assertTrue(labelled.withShortLabel(battery, null, "B").shortLabels.isEmpty())
    }

    @Test fun customSensorIconsLabelsAndColorModesFollowDeleteAndDuplicate() {
        val sensor = CustomSensor(title = "Fixture", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "(.*)"))
        val content = ProfileContent().saveCustomSensor(sensor, true, true, false, PlotRange(-1.0, 1.0), null)
        val styled = content.copy(appearance = content.appearance.copy(
            sensorIcons = mapOf(sensor.id to "Cpu"), shortLabels = mapOf(sensor.id to "Fx")))
        val fresh = styled.withFreshCustomIds()
        val id = fresh.appearance.registry.customSensors.single().id
        assertEquals(mapOf(id to "Cpu"), fresh.appearance.sensorIcons)
        assertEquals(mapOf(id to "Fx"), fresh.appearance.shortLabels)
        val deleted = styled.deleteCustomSensor(sensor.id)
        assertTrue(deleted.appearance.sensorIcons.isEmpty())
        assertTrue(deleted.appearance.shortLabels.isEmpty())
    }
}
