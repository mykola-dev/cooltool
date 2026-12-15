package ds.cooltool.metrics

import com.google.re2j.Pattern
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Process: a [ShellProgram] run through Shell Link; its location is the command line.
 * Http: a GET request ([HttpAddress]); its location is the web address, which may carry credentials.
 * Derived: another, built-in sensor's reading as text ([derivedInput]); [CustomRecipe.source] names it, no binding.
 * HomeAssistant: one entity's state or attribute ([HomeAssistantEntityRef]) from the server set up on this
 * device; its location is the entity reference, the server address and token are never part of a profile.
 */
enum class CustomSourceKind { Attribute, Document, Process, Http, Derived, HomeAssistant }

/**
 * The total time one read of this kind may take (`docs/custom-sensors.md`). Every layer that
 * enforces a limit agrees with it: [HttpSource] totals, the worker deadline and watchdog, the Shell
 * link helper and client, and the engine's per-sensor timeout.
 */
val CustomSourceKind.timeoutMillis: Long get() = if (this == CustomSourceKind.Http || this == CustomSourceKind.HomeAssistant) 60_000L else 10_000L

/** Sources read over the network in this process ([CustomSourceKind.Http], [CustomSourceKind.HomeAssistant]). */
val CustomSourceKind.network: Boolean get() = this == CustomSourceKind.Http || this == CustomSourceKind.HomeAssistant
enum class CustomValueKind { Number, Text }

/** Portable instructions, never a concrete local path or permission. */
data class CustomRecipe(
    val sourceKind: CustomSourceKind = CustomSourceKind.Attribute,
    val instructions: String = "",
    val pattern: String,
    val replacement: String? = null,
    val valueKind: CustomValueKind = CustomValueKind.Number,
    val formula: String = "",
    val suffix: String = "",
    val decimals: Int = 1,
    val version: Int = 1,
    val engine: String = "re2j-1",
    /** Steps after the first ([pattern] → [replacement]), applied in order to the previous result. */
    val steps: List<RecipeStep> = emptyList(),
    /** What the panel shows in place of the value when a read fails, for every source kind. */
    val errorText: String = DefaultErrorText,
    /** The built-in sensor a [CustomSourceKind.Derived] recipe reads; null for every other kind. */
    val source: PanelMetric? = null,
    /**
     * An on/off value: the result `on`, `true` or `1` reads as 1 and `off`, `false` or `0` as 0 (any
     * case), so a gauge is empty or full; the text shows [onText] or [offText]. Both or neither are set.
     */
    val onText: String? = null,
    val offText: String? = null,
) {
    init {
        need((sourceKind == CustomSourceKind.Derived) == (source != null) && source?.isCustom != true) { ProblemKind.DerivedReadsBuiltIn() }
        need(steps.size < MaxRecipeSteps) { ProblemKind.TooManySteps(MaxRecipeSteps) }
        need(version == 1 && engine == "re2j-1") { ProblemKind.UnsupportedRecipe() }
        require(instructions.length <= 512 && instructions.none { it.isISOControl() })
        need(pattern.length in 1..512) { ProblemKind.PatternLength(1, 512) }
        require(replacement == null || replacement.length <= 256)
        require(formula.length <= 256 && suffix.length <= 16 && suffix.none { it.isISOControl() })
        require(decimals in 0..6)
        need(valueKind != CustomValueKind.Text || formula.isEmpty()) { ProblemKind.TextHasNoFormula() }
        require(errorText.length <= MaxErrorText && errorText.none { it.isISOControl() })
        need((onText == null) == (offText == null)) { ProblemKind.OnOffNeedsBothTexts() }
        listOfNotNull(onText, offText).forEach { require(it.length in 1..MaxStateText && it.none(Char::isISOControl)) }
        need(!binary || valueKind == CustomValueKind.Number && formula.isEmpty()) { ProblemKind.OnOffIsPlainNumber() }
    }

    /** True for an on/off value ([onText], [offText]). */
    val binary: Boolean get() = onText != null

    /** The text an on/off [value] shows; null for any other recipe. */
    fun stateText(value: Double): String? = if (!binary) null else if (value >= .5) onText else offText
}

/** Longest on/off text. */
const val MaxStateText = 32

/** The words an on/off value reads as on and as off, any case. */
private val OnWords = setOf("on", "true", "1")
private val OffWords = setOf("off", "false", "0")

/** The panel text of an Http sensor whose read failed, unless the recipe says otherwise. */
const val DefaultErrorText = "—"
const val MaxErrorText = 32

/** Steps in a recipe, the first ([CustomRecipe.pattern]) included. */
const val MaxRecipeSteps = 8

/**
 * One step after the first: finds the first match of [pattern] in the previous step's result and
 * outputs [with] (`$0` the whole match, `$1` the first group). A step that does not match passes
 * the previous result on unchanged.
 */
data class RecipeStep(val pattern: String, val with: String = "\$0") {
    init {
        need(pattern.length in 1..512) { ProblemKind.PatternLength(1, 512) }
        require(with.length <= 256 && with.none { it.isISOControl() })
    }
}

/** What the first step outputs: the stored replacement, or `$1` when the pattern has a group, else `$0`. */
fun CustomRecipe.firstWith(): String = replacement ?: try {
    if (Pattern.compile(pattern).groupCount() > 0) "\$1" else "\$0"
} catch (_: com.google.re2j.PatternSyntaxException) { "\$0" }

data class CustomBinding(val kind: CustomSourceKind, val location: String) {
    init {
        require(location.length in 1..1024 && location.none { it.isISOControl() })
        need(when (kind) {
            CustomSourceKind.Attribute -> CustomPaths.allowed(location)
            CustomSourceKind.Document -> location.startsWith("content://")
            CustomSourceKind.Process -> ShellCommand.parse(location)?.line == location
            CustomSourceKind.Http -> HttpAddress.allowed(location)
            CustomSourceKind.HomeAssistant -> HomeAssistantEntityRef.parse(location) != null
            CustomSourceKind.Derived -> false
        }) { ProblemKind.UnsupportedBinding() }
    }
}

/** Exact logical families; canonical descriptor verification is the Android reader's job. */
object CustomPaths {
    private val frequency = Regex("/sys/devices/system/cpu/cpufreq/policy[0-9]+/(scaling_cur_freq|cpuinfo_max_freq)")
    private val thermal = Regex("/sys/class/thermal/thermal_zone[0-9]+/(temp|type)")
    private val power = Regex("/sys/class/power_supply/[A-Za-z0-9_-]{1,64}/(current_now|voltage_now|temp|capacity|status|type)")
    fun allowed(path: String) = path in setOf("/proc/meminfo", "/proc/uptime", "/proc/loadavg") ||
        frequency.matches(path) || thermal.matches(path) || power.matches(path)
}

data class RecipeResult(
    val raw: String,
    val matchStart: Int,
    val matchEnd: Int,
    val groups: List<String?>,
    val extracted: String,
    val value: MetricValue,
    /** Each later step's output; null where the step did not match and passed its input on. */
    val stepOutputs: List<String?> = emptyList(),
)

class RecipeFailure(
    val problem: Problem, val raw: String, val matchStart: Int, val matchEnd: Int,
    val groups: List<String?>, val extracted: String?,
    val stepOutputs: List<String?> = emptyList(),
    /** One or two words for the Sensors list (see [Brief]); the message stays for the source preview. */
    val brief: String = Brief.Invalid,
) : IllegalArgumentException(problem.english)


/** Bounded, compiled once per revision; contains no IO, shell or platform APIs. */
class CompiledRecipe(val recipe: CustomRecipe) {
    private val pattern: Pattern
    private val replacement: List<ReplacementPart>
    private val formula: CustomFormula?
    private val steps: List<Pair<Pattern, List<ReplacementPart>>>
    init {
        pattern = try { Pattern.compile(recipe.pattern) }
        catch (error: com.google.re2j.PatternSyntaxException) {
            throw ProblemException(ProblemKind.InvalidPattern(error.description.orEmpty()), cause = error)
        }
        need(pattern.programSize() <= 4096 && pattern.groupCount() <= 16) { ProblemKind.PatternTooComplex() }
        replacement = parseReplacement(recipe.replacement ?: if (pattern.groupCount() > 0) "\$1" else "\$0", pattern.groupCount())
        formula = if (recipe.valueKind == CustomValueKind.Number && !recipe.binary) CustomFormula.compile(recipe.formula) else null
        steps = recipe.steps.mapIndexed { index, step ->
            val compiled = try { Pattern.compile(step.pattern) } catch (error: com.google.re2j.PatternSyntaxException) {
                throw ProblemException(ProblemKind.InStep(index + 2, ProblemKind.InvalidPattern(error.description.orEmpty())), cause = error)
            }
            need(compiled.programSize() <= 4096 && compiled.groupCount() <= 16) { ProblemKind.InStep(index + 2, ProblemKind.PatternTooComplex()) }
            compiled to parseReplacement(step.with, compiled.groupCount())
        }
    }

    private fun render(parts: List<ReplacementPart>, matcher: com.google.re2j.Matcher) = buildString {
        parts.forEach { part ->
            val text = when (part) {
                is ReplacementPart.Literal -> part.text
                is ReplacementPart.Group -> matcher.group(part.index) ?: throw ProblemException(ProblemKind.GroupNotParticipating(), Brief.NoMatch)
            }
            if (length + text.length > 256) throw ProblemException(ProblemKind.OutputTooLong(256), Brief.TooLarge)
            append(text)
        }
    }

    fun evaluate(bytes: ByteArray, maxBytes: Int = 4096): RecipeResult {
        need(bytes.size <= maxBytes, Brief.TooLarge) { ProblemKind.SourceTooLarge(maxBytes) }
        val raw = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        var start = -1
        var end = -1
        var groups = emptyList<String?>()
        var output: String? = null
        val outputs = mutableListOf<String?>()
        try {
            val matcher = pattern.matcher(raw)
            if (!matcher.find()) throw ProblemException(ProblemKind.NoMatch(), Brief.NoMatch)
            start = matcher.start()
            end = matcher.end()
            groups = (0..pattern.groupCount()).map { matcher.group(it)?.take(256) }
            if (matcher.end() <= matcher.start()) throw ProblemException(ProblemKind.EmptyMatch(), Brief.NoMatch)
            val extracted = render(replacement, matcher)
            output = extracted
            var current = extracted
            steps.forEachIndexed { index, (stepPattern, parts) ->
                val stepMatcher = stepPattern.matcher(current)
                val next = if (stepMatcher.find()) try { render(parts, stepMatcher) }
                    catch (error: IllegalArgumentException) {
                        throw ProblemException(ProblemKind.InStep(index + 2, error.problem), (error as? ProblemException)?.brief ?: Brief.Invalid)
                    }
                    else null
                outputs += next
                if (next != null) current = next
            }
            if (current.isEmpty()) throw ProblemException(ProblemKind.EmptyResult(), Brief.NoMatch)
            val value = if (recipe.binary) {
                when (current.trim(' ', '\t', '\r', '\n').lowercase()) {
                    in OnWords -> MetricValue.Number(1.0)
                    in OffWords -> MetricValue.Number(0.0)
                    else -> throw ProblemException(ProblemKind.NotOnOrOff(), Brief.BadData)
                }
            } else if (formula != null) {
                val input = current.trim(' ', '\t', '\r', '\n')
                MetricValue.Number(try { formula.evaluate(CustomFormula.number(input)) }
                    catch (error: IllegalArgumentException) { throw ProblemException(error.problem, Brief.BadNumber) })
            } else {
                if (current.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) {
                    throw ProblemException(ProblemKind.NotSingleLine(), Brief.BadText)
                }
                MetricValue.Label(current)
            }
            return RecipeResult(raw, matcher.start(), matcher.end(), groups, extracted, value, outputs)
        } catch (error: IllegalArgumentException) {
            throw RecipeFailure(error.problem, raw, start, end, groups, output, outputs,
                (error as? ProblemException)?.brief ?: Brief.Invalid)
        }
    }
}

private sealed interface ReplacementPart {
    data class Literal(val text: String) : ReplacementPart
    data class Group(val index: Int) : ReplacementPart
}

private fun parseReplacement(text: String, groups: Int): List<ReplacementPart> {
    val result = mutableListOf<ReplacementPart>()
    var i = 0
    while (i < text.length) {
        when (val c = text[i++]) {
            '\\' -> {
                need(i < text.length && text[i++] == '\\') { ProblemKind.DoubledBackslash() }
                result += ReplacementPart.Literal("\\")
            }
            '$' -> {
                need(i < text.length) { ProblemKind.DanglingDollar() }
                if (text[i] == '$') { i++; result += ReplacementPart.Literal("$"); continue }
                val braced = text[i] == '{'
                if (braced) i++
                val start = i
                while (i < text.length && text[i] in '0'..'9') i++
                need(i > start) { ProblemKind.ExpectedGroupNumber() }
                val index = text.substring(start, i).toIntOrNull()
                need(index != null && index in 0..groups) { ProblemKind.NoSuchGroup() }
                if (braced) { need(i < text.length && text[i++] == '}') { ProblemKind.UnclosedGroup() } }
                result += ReplacementPart.Group(index)
            }
            else -> result += ReplacementPart.Literal(c.toString())
        }
    }
    return result
}

/** The text the value comes from: the last step that matched, or the first step's output. */
fun RecipeResult.finalText() = stepOutputs.lastOrNull { it != null } ?: extracted

/**
 * A reading as a [CustomSourceKind.Derived] recipe sees it: a number in its native units written
 * plainly (`42.5`, never `4.25E1`), a text reading as its text; null without a value.
 */
fun MetricSample.derivedInput(): String? = when (val data = value?.takeIf { state.hasReading }) {
    is MetricValue.Number -> data.value.takeIf(Double::isFinite)?.let {
        java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()
    }
    is MetricValue.Label -> data.text
    is MetricValue.Satellites -> "${data.used}/${data.visible}"
    is MetricValue.Clock -> data.text
    null -> null
}

/** Every built-in reading is short; a longer text is not one. */
const val DerivedInputLimit = 4096
