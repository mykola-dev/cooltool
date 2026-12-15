package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class CustomRecipeTest {
    private fun extract(pattern: String, input: String, replacement: String? = null, formula: String = "") =
        CompiledRecipe(CustomRecipe(pattern = pattern, replacement = replacement, formula = formula))
            .evaluate(input.toByteArray())
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch (_: IllegalArgumentException) { }
    }
    @Test fun namedFieldAndConversionPreserveActualZeroAndSign() {
        val value = extract("(?m)^Cached:\\s+([0-9]+) kB$", "MemFree: 123 kB\nCached: 2048 kB\n", formula = "x/1024")
        assertEquals(MetricValue.Number(2.0), value.value)
        assertEquals("2048", value.groups[1])
        assertEquals(MetricValue.Number(0.0), extract("([0-9]+)", "0").value)
        assertEquals(MetricValue.Number(-4.0), extract("(-?[0-9]+)", "-4").value)
        rejects { extract("Cached: ([0-9]+)", "MemFree: 0") }
    }
    @Test fun firstMatchDefaultGroupsAndUnsupportedSyntax() {
        assertEquals(MetricValue.Number(12.0), extract("[0-9]+", "12 34").value)
        assertEquals(MetricValue.Number(12.0), extract("([0-9]+)", "12 34").value)
        rejects { extract("(?=1)", "1") }
        rejects { extract("(1)\\1", "11") }
        rejects { extract("^", "1") }
        rejects { extract("(1)?2", "2") }
        rejects { extract("(1)", "1", "\$10") }
        rejects { extract("(1)", "1", "\${1") }
        rejects { extract("(1)", "1", "\\n") }
    }
    @Test fun replacementEscapesAndBoundedOutput() {
        val recipe = CustomRecipe(pattern = "(a)", replacement = "\$\$\\\\\${1}0", valueKind = CustomValueKind.Text)
        assertEquals(MetricValue.Label("$\\a0"), CompiledRecipe(recipe).evaluate("a".toByteArray()).value)
        rejects { extract("(.*)", "a".repeat(257)) }
        rejects { CompiledRecipe(recipe).evaluate(ByteArray(4097)) }
        try { CompiledRecipe(recipe).evaluate(byteArrayOf(0xC3.toByte(), 0x28)); fail() }
        catch (_: java.nio.charset.CharacterCodingException) { }
        assertEquals(MetricValue.Number(1.0), extract("(1)", "\uFEFF1").value)
    }
    @Test fun textControlAndNonDecimalRejections() {
        listOf("1e2", "NaN", "Infinity", "1,2", "1 V", "0x10", "").forEach {
            rejects { CustomFormula.number(it) }
        }
        rejects { CompiledRecipe(CustomRecipe(pattern = "(?s).+", valueKind = CustomValueKind.Text)).evaluate("a\nb".toByteArray()) }
    }
    @Test fun arithmeticPrecedenceLeftAssociativityAndErrors() {
        assertEquals(5.0, CustomFormula.compile("x / 2 + 3 * 2 - (4 - -1)").evaluate(8.0), 0.0)
        assertEquals(1.0, CustomFormula.compile("8/4/2").evaluate(0.0), 0.0)
        listOf("1/0", "x / -0", "2x", "foo(x)", "x+", "1e2", "+x", "-".repeat(33) + "x").forEach {
            rejects { CustomFormula.compile(it).evaluate(1.0) }
        }
        rejects { CustomFormula.compile("x*x").evaluate(Double.MAX_VALUE) }
        rejects { CustomFormula.compile("x*x").evaluate(Double.MIN_VALUE) }
        rejects { CustomFormula.compile("x").evaluate(Double.NaN) }
    }
    @Test fun hostileRegexWorkBudgetsAndFlags() {
        rejects { CompiledRecipe(CustomRecipe(pattern = "(a){1000}{1000}")) }
        rejects { CompiledRecipe(CustomRecipe(pattern = "(a)".repeat(17))) }
        val compiled = CompiledRecipe(CustomRecipe(pattern = "(?mi)^a: ([0-9]+)$"))
        assertEquals(MetricValue.Number(7.0), compiled.evaluate("other\nA: 7\nlast".toByteArray()).value)
        rejects { extract("(a+)+b", "a".repeat(4096)) }
    }
    @Test fun allowlistDoesNotAcceptTraversalOrArbitraryFiles() {
        listOf("/proc/meminfo", "/proc/uptime", "/proc/loadavg",
            "/sys/devices/system/cpu/cpufreq/policy10/scaling_cur_freq",
            "/sys/class/thermal/thermal_zone12/temp",
            "/sys/class/power_supply/battery/current_now").forEach { assertTrue(CustomPaths.allowed(it)) }
        listOf("/proc/stat", "/proc/self/mem", "/proc//meminfo", "/proc/../proc/meminfo",
            "/sys/class/thermal/thermal_zone1/temp/x", "/dev/zero", "/data/secret",
            "/sys/class/power_supply/battery/current_max").forEach { assertFalse(CustomPaths.allowed(it)) }
    }
    @Test fun recipesRoundTripAndExportsCarryBindings() {
        val sensor = CustomSensor(title = "Uptime", shortLabel = "UP", unit = MetricUnit.Tasks,
            recipe = CustomRecipe(pattern = "([0-9.]+)"), binding = CustomBinding(CustomSourceKind.Attribute, "/proc/uptime"))
        val content = ProfileContent(PanelAppearance(widthDp = 280)).addCustomSensor(sensor)
        val collection = ProfileCollection("test", listOf(PanelProfile("test", "Test", content = content)))
        assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        val portable = ProfileCodec.export(collection.active)
        assertTrue(portable.contains("/proc/uptime"))
        assertEquals(sensor.binding, ProfileCodec.decode(portable).content.appearance.registry.customSensors.single().binding)
        assertNotEquals(sensor.id, content.withFreshCustomIds().appearance.registry.customSensors.single().id)
        rejects { CustomRecipe(engine = "future", pattern = ".") }
    }
    @Test fun diagnosticsKeepRawAndGroupsEvenWhenNumericConversionFails() {
        try {
            extract("value=(.+)", "value=nope", formula = "x/2")
            fail()
        } catch (error: RecipeFailure) {
            assertEquals("value=nope", error.raw)
            assertEquals("nope", error.groups[1])
            assertEquals("nope", error.extracted)
            assertEquals(0, error.matchStart)
        }
    }
    @Test fun cosmeticFieldsDoNotChangeAcquisitionIdentity() {
        val sensor = CustomSensor(title = "Example", shortLabel = "X", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(pattern = "(.*)", instructions = "local", decimals = 1))
        assertEquals(sensor.readIdentity(), sensor.copy(title = "Renamed", shortLabel = "Y",
            recipe = sensor.recipe!!.copy(instructions = "new notes", decimals = 4)).readIdentity())
        assertNotEquals(sensor.readIdentity(), sensor.copy(recipe = sensor.recipe!!.copy(suffix = "mA")).readIdentity())
    }
}
