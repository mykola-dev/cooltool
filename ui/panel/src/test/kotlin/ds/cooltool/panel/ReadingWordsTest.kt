package ds.cooltool.panel

import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.CpuMethod
import ds.cooltool.metrics.DiskMethod
import ds.cooltool.metrics.MemoryMethod
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.TextStates
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Every key core can show has a translated resource; a new one without a mapping fails here. */
class ReadingWordsTest {
    @Test
    fun everyBuiltInSensorHasATitle() {
        PanelMetric.entries.forEach { assertNotNull(it.storageKey, sensorTitleRes(it)) }
    }

    @Test
    fun everyMethodHasATitle() {
        (CpuMethod.entries + MemoryMethod.entries + DiskMethod.entries).forEach { assertNotNull(it.id, methodRes(it)) }
    }

    @Test
    fun everyBriefHasText() {
        val briefs = Brief::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
        assert(briefs.size > 20)
        briefs.forEach { assertNotNull(it, briefRes(it)) }
        assertNull(briefRes(Brief.http(404)))
    }

    @Test
    fun everyWordStateHasText() {
        val names = setOf("USB", "Wi-Fi", "Ethernet", "VPN", "Bluetooth")
        PanelMetric.entries.mapNotNull(TextStates::of).flatten().forEach {
            if (it in names) assertNull(it, stateRes(it)) else assertNotNull(it, stateRes(it))
        }
    }

    @Test
    fun ownNamesWinAndOtherStatesUseTheAppsWords() {
        val upper = { text: String -> text.uppercase() }
        assertEquals("Mine", TextStates.rename(PanelMetric.BatteryStatus, "Charging", mapOf("Charging" to "Mine"), upper))
        assertEquals("FULL", TextStates.rename(PanelMetric.BatteryStatus, "Full", mapOf("Charging" to "Mine"), upper))
        assertEquals("Tunnel + WI-FI",
            TextStates.rename(PanelMetric.NetworkTransport, "VPN + Wi-Fi", mapOf("VPN" to "Tunnel"), upper))
    }
}
