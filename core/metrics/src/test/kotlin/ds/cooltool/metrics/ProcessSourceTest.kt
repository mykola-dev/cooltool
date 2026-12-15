package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class ProcessSourceTest {
    private fun shown(output: String) =
        (CompiledRecipe(CustomPresets.TopProcess.recipe).evaluate(output.toByteArray()).value as MetricValue.Label).text

    @Test fun commandLinesStartWithAListedProgramAndNeverReachAShell() {
        val command = ShellCommand.parse("  top  -b -n 1\t-m 5 ")!!
        assertEquals(ShellProgram.Top, command.program)
        assertEquals("top -b -n 1 -m 5", command.line)
        assertEquals("uptime", ShellCommand.parse("uptime")!!.line)
        assertNull(ShellCommand.parse("sh -c reboot"))
        assertNull(ShellCommand.parse("/system/bin/top"))
        assertNull(ShellCommand.parse(""))
        assertNull(ShellCommand.parse("ps " + List(40) { "x" }.joinToString(" ")))
        assertEquals(ShellProgram.entries.size, ShellProgram.entries.map { it.line() }.mapNotNull(ShellCommand::parse).size)
    }

    @Test fun processBindingsAreNormalizedCommandLines() {
        CustomBinding(CustomSourceKind.Process, "dumpsys battery")
        assertThrows(IllegalArgumentException::class.java) { CustomBinding(CustomSourceKind.Process, "rm -rf /") }
        assertThrows(IllegalArgumentException::class.java) { CustomBinding(CustomSourceKind.Process, "top  -b") }
    }

    @Test fun topPresetSkipsTopItselfAndShortensNames() {
        assertEquals("debug", shown("top                          7.4\nds.cooltool.debug            114\ncom.android.systemui 29.6\n"))
        assertEquals("gms", shown("toybox 3\ncom.google.android.gms      88.4\n"))
        assertEquals("googlequicksearchbox:googleapp", shown("com.google.android.googlequicksearchbox:googleapp 50.0"))
        assertEquals("composer-service", shown("vendor.qti.hardware.display.composer-service 29.6"))
        assertEquals("system_server", shown("system_server  25.9\n"))
        // Kernel threads, listed in brackets, keep only their base name; a dot inside never leaves "foo]".
        assertEquals("kswapd0", shown("[kswapd0]   103\n"))
        assertEquals("kworker", shown("[kworker/u16:3-events_unbound] 12.0\n"))
        assertEquals("irq", shown("[irq/123-qcom.foo] 4\n"))
        // A header line some builds print is passed over.
        assertEquals("system_server", shown("NAME          %CPU\nsystem_server  25.9\n"))
    }

    @Test fun stepsRunInOrderAndANonMatchingStepPassesItsInputOn() {
        val recipe = CustomRecipe(pattern = "v=(\\w+)", valueKind = CustomValueKind.Text, decimals = 0,
            steps = listOf(RecipeStep("^nomatch$", "x"), RecipeStep("(\\w{3})", "[\$1]")))
        val result = CompiledRecipe(recipe).evaluate("a v=abcdef b".toByteArray())
        assertEquals("abcdef", result.extracted)
        assertEquals(listOf(null, "[abc]"), result.stepOutputs)
        assertEquals(MetricValue.Label("[abc]"), result.value)
        // A later step feeds the formula of a number sensor.
        val number = CustomRecipe(pattern = "(\\d+) kB", formula = "x/2", steps = listOf(RecipeStep("\\d{2}")))
        assertEquals(MetricValue.Number(6.0), CompiledRecipe(number).evaluate("1234 kB".toByteArray()).value)
        assertEquals(recipe, CustomRecipeCodec.decode(CustomRecipeCodec.encode(recipe)))
    }

    @Test fun topPresetIsSeededAsAProcessSensorAndCanBeReset() {
        val preset = CustomPresets.TopProcess
        assertTrue(preset in CustomPresets.all)
        assertEquals(CustomSourceKind.Process, preset.sensor().binding!!.kind)
        val appearance = ProfileContent(PanelAppearance.fresh()).withCustomPresets(listOf(preset)).appearance
        val sensor = appearance.registry.customSensors.single()
        assertEquals(preset.key, sensor.preset)
        assertFalse(appearance.differsFromPreset(sensor.id))
        val edited = appearance.withCustomDefinition(sensor.copy(title = "Busy"), null)
        assertTrue(edited.differsFromPreset(sensor.id))
        assertFalse(edited.withPresetRestored(sensor.id).differsFromPreset(sensor.id))
        val iconOnly = appearance.copy(sensorIcons = mapOf(sensor.id to "Battery"))
        assertTrue(iconOnly.differsFromPreset(sensor.id))
        assertFalse(iconOnly.withPresetRestored(sensor.id).differsFromPreset(sensor.id))
        assertTrue(appearance.copy(sensorIcons = emptyMap()).differsFromPreset(sensor.id))
    }

    @Test fun shellPresetsReadTypicalDumpsysAndUptimeOutput() {
        fun value(preset: CustomPreset, output: String) = CompiledRecipe(preset.recipe).evaluate(output.toByteArray()).value
        val battery = "Current Battery Service state:\n  AC powered: false\n  Charge counter: 2223000\n  cycle count: 366\n"
        assertEquals(MetricValue.Number(366.0), value(CustomPresets.BatteryCycles, battery))
        assertEquals(MetricValue.Number(2223.0), value(CustomPresets.BatteryCharge, battery))
        assertEquals(MetricValue.Label("chrome"), value(CustomPresets.ForegroundApp,
            "  mCurrentFocus=Window{4f2a1c u0 com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity}\n"))
        assertEquals(MetricValue.Number(1.23), value(CustomPresets.LoadAverage,
            " 10:00:00 up 2 days,  3:04,  0 users,  load average: 1.23, 1.10, 0.98\n"))
        val displays = "Display 4630946747577212034 (HWC display 0):\n    renderRate=120.00 Hz\n    activeMode={id=1, vsyncRate=120.00 Hz}\n"
        assertEquals(MetricValue.Number(120.0), value(CustomPresets.DisplayRefreshRate, displays))
        // It follows the Process run interval, not an interval of its own.
        val added = ProfileContent(PanelAppearance.fresh()).withCustomPresets(listOf(CustomPresets.DisplayRefreshRate))
        val id = added.appearance.registry.customSensors.single().id
        assertEquals(10_000L, added.sampling.requestedMillis(id, added.appearance.registry))
        assertTrue(added.sampling.overrides.isEmpty())
        // A device without the line stays unavailable rather than reading zero.
        assertNull(runCatching { value(CustomPresets.BatteryCycles, "Charge counter: 1\n") }.getOrNull())
        listOf(CustomPresets.BatteryCycles, CustomPresets.BatteryCharge, CustomPresets.ForegroundApp, CustomPresets.LoadAverage).forEach {
            assertTrue(it in CustomPresets.all)
            assertEquals(it.location, ShellCommand.parse(it.location!!)!!.line)
        }
    }
}
