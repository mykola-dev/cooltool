package ds.cooltool

import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import ds.cooltool.metrics.*
import ds.cooltool.overlay.PanelState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt

/** Test APK only: real WindowManager bounds, retained screen-cycle window and Stop cleanup. */
object PanelBehaviorProbe {
    fun run(instrumentation: Instrumentation): Bundle = runBlocking {
        val graph = instrumentation.targetContext.applicationContext as CoolToolApplication
        val saved = graph.profileStore.profiles.first().active
        val result = Bundle()
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY)
        fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)).bufferedReader().use { it.readText() }
        fun window(): String = Regex("Window #\\d+ Window\\{[^\\n]*CoolTool live panel[^\\n]*\\n[\\s\\S]*?(?=  Window #|$)")
            .find(shell("dumpsys window windows"))?.value.orEmpty()
        fun token() = Regex("Window\\{([^}]+)").find(window())?.groupValues?.get(1) ?: error("No panel token")
        fun bounds(): Pair<Int, Int> {
            val match = Regex(" frame=\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]").find(window()) ?: error("No panel frame")
            val (l, t, r, b) = match.destructured
            return (r.toInt() - l.toInt()) to (b.toInt() - t.toInt())
        }
        suspend fun select(style: PanelAppearance) {
            main {
                graph.appearanceEditor.begin()
                graph.appearanceEditor.change(style)
            }
            withTimeout(5_000) { graph.panelAppearance.first { it == style } }
            delay(600)
        }
        try {
            main { graph.panelControl.stop() }
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Off } }
            instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(5_000) { graph.appearanceEditor.state.first { it.saved != null } }
            val base = graph.appearanceEditor.state.value.effective.copy(visibleMetrics = emptySet(), gauges = emptySet(),
                charts = emptyList(), widthDp = 0, minimumHeightDp = 0)
            select(base)
            main { graph.panelControl.start() }
            withTimeout(10_000) { graph.panelControl.state.first { it == PanelState.Attached } }
            delay(700)
            val auto = bounds()
            check(auto.first == auto.second * 3) { "Empty Auto must be 3:1, got $auto" }
            val density = instrumentation.targetContext.resources.displayMetrics.density
            check(auto.second >= (24 * density).roundToInt()) { "Empty Auto height below fallback: $auto" }
            result.putString("emptyAuto", "${auto.first} x ${auto.second} px")
            for (mode in listOf("Off", "History", "Equalizer")) {
                val style = base.copy(charts = when (mode) {
                    "History" -> listOf(ChartLane(ChartSource.History(PanelMetric.CpuSystem)))
                    "Equalizer" -> listOf(ChartLane(ChartSource.Equalizer))
                    else -> emptyList()
                }, widthDp = 1, minimumHeightDp = 1)
                select(style.copy(widthDp = 0, minimumHeightDp = 0))
                check(bounds() == auto) { "$mode Auto differs from empty-panel size: ${bounds()}" }
                select(style)
                val size = bounds()
                val expected = density.roundToInt()
                check(size == expected to expected) { "$mode explicit 1 dp failed: $size" }
                select(style.copy(visibleMetrics = setOf(PanelMetric.BatteryLevel), gauges = setOf(PanelMetric.BatteryLevel)))
                check(bounds() == expected to expected) { "$mode content overrode explicit size: ${bounds()}" }
                result.putString(mode, "Auto and 1 dp bounds respected, with and without content")
            }
            select(base.copy(visibleMetrics = setOf(PanelMetric.BatteryLevel), charts = listOf(ChartLane(ChartSource.History(PanelMetric.BatteryLevel)))))
            delay(1_000)
            val beforeToken = token()
            shell("input keyevent 223")
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Suspended } }
            check(token() == beforeToken) { "Sleep replaced window" }
            delay(500)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            withTimeout(10_000) { graph.panelControl.state.first { it == PanelState.Attached } }
            check(token() == beforeToken) { "Wake replaced window" }
            result.putString("screenCycle", "same WindowManager window retained through sleep/wake")
            main { graph.panelControl.stop() }
            withTimeout(5_000) { graph.panelControl.state.first { it == PanelState.Off } }
            delay(300)
            check(window().isEmpty()) { "Stop left a panel window" }
            check(!shell("dumpsys activity services ds.cooltool.debug").contains(".overlay.PanelService")) {
                "Stop left PanelService"
            }
            result.putString("stop", "PanelService and live panel window removed")
        } finally {
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            main { graph.panelControl.stop(); graph.appearanceEditor.cancel() }
            graph.profileStore.update { collection -> collection.replace(saved.copy(
                revision = collection.profiles.first { it.id == saved.id }.revision + 1)) }
        }
        result
    }
}
