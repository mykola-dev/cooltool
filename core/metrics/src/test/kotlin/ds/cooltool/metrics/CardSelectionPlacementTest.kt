package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CardSelectionPlacementTest {
    private val a = PanelMetric.BatteryLevel
    private val b = PanelMetric.MemoryAvailable
    private val c = PanelMetric.CpuSystem
    private val d = PanelMetric.BatteryVoltage
    private val e = PanelMetric.BatteryTemperature
    private val f = PanelMetric.BatteryCurrent
    private val empty = PanelAppearance(visibleMetrics = emptySet(), gauges = emptySet())

    @Test fun labelsPreferTwoRowsFromEmptyOrOneCardAndFollowSelectionOrder() {
        var style = empty
        for (metric in listOf(a, b, c, d, e, f)) style = style.withVisibility(metric, true)
        assertEquals(listOf(listOf(a, c, e), listOf(b, d, f)), style.rows(false))
        assertEquals(listOf(listOf(a), listOf(b)), empty.withVisibility(a, true).withVisibility(b, true).rows(false))
    }

    @Test fun labelsRespectAnExplicitSingleRow() {
        val style = empty.copy(visibleMetrics = setOf(a, b), labelRows = listOf(listOf(b, a)))
            .withVisibility(c, true).withVisibility(d, true)
        assertEquals(listOf(listOf(b, a, c, d)), style.rows(false))
    }

    @Test fun labelsFillThreeRowsEvenlyWithTopPriorityAndKeepSpaces() {
        var style = empty.copy(visibleMetrics = setOf(a, b, c), labelRows = listOf(listOf(a), listOf(b), listOf(c)))
            .withLabelSpaces(a, 3)
        for (metric in listOf(d, e, f)) style = style.withVisibility(metric, true)
        assertEquals(listOf(listOf(a, d), listOf(b, e), listOf(c, f)), style.rows(false))
        assertEquals(4, style.labelCells(a))
    }

    @Test fun addingToUnevenRowsDoesNotReorderExistingCards() {
        val style = empty.copy(visibleMetrics = setOf(a, b, c, d), labelRows = listOf(listOf(a, b, c), listOf(d)))
            .withVisibility(e, true).withVisibility(f, true)
        assertEquals(listOf(listOf(a, b, c), listOf(d, e, f)), style.rows(false))
    }

    @Test fun removalCompactsRowsAndReadditionDoesNotRestoreTheOldPosition() {
        val style = empty.copy(visibleMetrics = setOf(a, b, c, d), labelRows = listOf(listOf(a, b), listOf(c, d)))
        val removed = style.withVisibility(a, false)
        assertEquals(listOf(listOf(b), listOf(c, d)), removed.labelRows)
        assertEquals(listOf(listOf(b, a), listOf(c, d)), removed.withVisibility(a, true).rows(false))
        assertEquals(listOf(listOf(a, b)), style.withVisibility(c, false).withVisibility(d, false).rows(false))
    }

    @Test fun hiddenStoredPositionsAreIgnoredWhenSelectingAgain() {
        val style = empty.copy(visibleMetrics = setOf(a, b), labelRows = listOf(listOf(c, b, a)))
            .withVisibility(c, true)
        assertEquals(listOf(listOf(b, a, c)), style.rows(false))
    }

    @Test fun gaugesNeverCreateAnExtraRowOrColumnAndBalanceExistingOnes() {
        for (orientation in GaugeOrientation.entries) {
            var style = empty.copy(gaugeOrientation = orientation)
            for (metric in listOf(a, b, c)) style = style.withGauge(metric, true)
            assertEquals(listOf(listOf(a, b, c)), style.rows(true))
            style = style.withRows(true, listOf(listOf(a), listOf(b), listOf(c)))
            for (metric in listOf(d, e, f)) style = style.withGauge(metric, true)
            assertEquals(listOf(listOf(a, d), listOf(b, e), listOf(c, f)), style.rows(true))
            val removed = style.withGauge(a, false)
            assertEquals(listOf(listOf(d), listOf(b, e), listOf(c, f)), removed.gaugeRows)
            assertEquals(listOf(listOf(d, a), listOf(b, e), listOf(c, f)), removed.withGauge(a, true).rows(true))
        }
    }

    @Test fun addingLabelsDoesNotChangeGaugesAndPlacementSurvivesProfileRoundTrip() {
        val style = empty.withGauge(a, true).withVisibility(c, true).withVisibility(b, true).withVisibility(d, true)
        assertEquals(listOf(listOf(a)), style.rows(true))
        val profile = PanelProfile("placement", "Placement", content = ProfileContent(style))
        assertEquals(style, ProfileCodec.decode(ProfileCodec.export(profile)).content.appearance)
    }
}
