package ds.cooltool.metrics

import java.util.Locale
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json

/**
 * Something a person reads about a failed read or a field's input: a stable [kind] and its
 * arguments (a number, short text, or another [Problem]). Android renders it from resources;
 * [english] is the canonical text for logs, JVM tests and diagnostics. Arguments never carry
 * an address, token or reading unless the kind says so.
 */
data class Problem(val kind: ProblemKind, val args: List<Any> = emptyList()) {
    init {
        require(args.size == kind.arity) { "${kind.name} takes ${kind.arity} arguments." }
        require(args.all { it is String || it is Int || it is Problem })
    }

    val english: String
        get() = String.format(Locale.ROOT, kind.english, *args.map { if (it is Problem) it.english else it.toString() }.toTypedArray())

    override fun toString() = english

    /** Text for a process boundary; [decode] restores it. */
    fun encode(): String = json().toString()

    private fun json(): JsonObject = JsonObject(mapOf(
        "kind" to JsonPrimitive(kind.name),
        "args" to JsonArray(args.map {
            when (it) {
                is Problem -> it.json()
                is Int -> JsonPrimitive(it)
                else -> JsonPrimitive(it.toString())
            }
        }),
    ))

    companion object {
        /** A problem [encode] wrote, or null for anything else. */
        fun decode(text: String): Problem? = try { decode(Json.parseToJsonElement(text).jsonObject) } catch (_: Exception) { null }

        private fun decode(json: JsonObject): Problem {
            val kind = ProblemKind.valueOf(json.getValue("kind").jsonPrimitive.content)
            val args = json.getValue("args").jsonArray.map { element ->
                when {
                    element is JsonObject -> decode(element)
                    element.jsonPrimitive.isString -> element.jsonPrimitive.content
                    else -> element.jsonPrimitive.contentOrNull!!.toInt()
                }
            }
            return Problem(kind, args)
        }
    }
}

/** A failure or invalid input that carries its [problem] and, for a read, its [brief]. */
open class ProblemException(val problem: Problem, val brief: String = Brief.Invalid, cause: Throwable? = null) :
    IllegalArgumentException(problem.english, cause)

/** [ProblemException] unless [condition] holds; the lazy form of `require` for text people read. */
@OptIn(ExperimentalContracts::class)
fun need(condition: Boolean, brief: String = Brief.Invalid, problem: () -> Problem) {
    contract { returns() implies condition }
    if (!condition) throw ProblemException(problem(), brief)
}

/** What went wrong, for people: the carried problem, or a plain Invalid for an internal check. */
val Throwable.problem: Problem get() = when (this) {
    is ProblemException -> problem
    is RecipeFailure -> problem
    is HttpFailure -> problem
    is HomeAssistantFailure -> problem
    else -> ProblemKind.Invalid()
}

/**
 * Kinds of [Problem]. Each [english] template takes `%1$s`… arguments in order; every kind has a
 * translated resource of the same arguments on the Android side.
 */
enum class ProblemKind(val english: String) {
    // Field input, shared by every form.
    Invalid("Invalid"),
    EnterCharacters("Enter %1\$s–%2\$s characters"),
    UpToCharacters("Up to %1\$s characters"),
    NoControlCharacters("No control characters"),
    NumberRange("%1\$s–%2\$s"),
    EnterBothNumbers("Enter both numbers"),
    MinimumBelowMaximum("Minimum must be below maximum"),
    EnterText("Enter the text to show"),
    EnterShortLabel("Enter 1–2 characters without spaces"),
    EnterOutput("Enter what to output, e.g. \$0"),
    FixStep("Fix the highlighted step"),
    CommandLimits("Up to %1\$s arguments and %2\$s characters"),
    NotHomeAssistantEntity("Not a Home Assistant entity"),
    TemplateLimits("At most %1\$s characters, no line breaks."),
    UnknownPlaceholder("Unknown placeholder {%1\$s}. Use {value}, {units}, {icon} or {label}."),
    OneIcon("Use {icon} at most once."),

    // Recipe definition.
    DerivedReadsBuiltIn("A derived sensor reads one built-in sensor."),
    TooManySteps("At most %1\$s steps."),
    UnsupportedRecipe("Unsupported recipe version or engine."),
    PatternLength("Pattern must contain %1\$s–%2\$s characters."),
    TextHasNoFormula("Text cannot have a formula."),
    OnOffNeedsBothTexts("An on/off value needs both texts."),
    OnOffIsPlainNumber("An on/off value is a number without a formula."),
    UnsupportedBinding("Unsupported source binding."),
    InvalidPattern("Unsupported or invalid RE2/J pattern: %1\$s"),
    PatternTooComplex("Regex exceeds work budget."),
    InStep("Step %1\$s: %2\$s"),
    DoubledBackslash("Only a doubled backslash is supported."),
    DanglingDollar("Dangling dollar."),
    ExpectedGroupNumber("Expected numeric group reference."),
    NoSuchGroup("Replacement references a nonexistent group."),
    UnclosedGroup("Unclosed group reference."),

    // Recipe evaluation.
    GroupNotParticipating("Referenced optional group did not participate."),
    OutputTooLong("Output exceeds %1\$s characters."),
    SourceTooLarge("Source exceeds %1\$s bytes; truncated data is not a reading."),
    NoMatch("Pattern did not match."),
    EmptyMatch("Selected match is empty."),
    EmptyResult("Result is empty."),
    NotOnOrOff("Not on or off."),
    NotSingleLine("Text must be a single line without controls."),
    NotUtf8("Response is not valid UTF-8."),
    UnsupportedResult("Unsupported custom result."),
    NonFiniteValue("Source returned a non-finite value."),
    SourceNoReading("Source sensor has no reading yet."),

    // Formula.
    NonFiniteInput("Non-finite input."),
    DivisionByZero("Division by zero."),
    ArithmeticOverflow("Arithmetic overflow."),
    ArithmeticUnderflow("Arithmetic underflow."),
    FormulaTooLong("Formula exceeds %1\$s tokens."),
    FormulaTooDeep("Formula nesting exceeds %1\$s levels."),
    MissingParenthesis("Missing closing parenthesis."),
    NotADecimal("Expected a decimal number without units or exponent."),
    NonFiniteDecimal("Non-finite decimal."),
    DecimalUnderflow("Decimal underflow."),
    UnexpectedFormulaToken("Unexpected formula token."),

    // Profile documents and the profile list.
    ProfileTooLarge("Profile exceeds %1\$s KiB."),
    NotProfile("Not a Cool Tool 2 profile."),
    BackupTooLarge("Backup exceeds %1\$s KiB."),
    UnsupportedProfileVersion("Unsupported profile schema version."),
    ProfileStringTooLong("Profile string exceeds %1\$s characters."),
    DuplicateProfileField("Profile contains a duplicate JSON field."),
    ProfileTooDeep("Profile nesting exceeds %1\$s levels."),
    ProfilesUnchanged("%1\$s Saved profiles were not changed."),
    DocumentUnreadable("Could not read this document."),
    DocumentAccessDenied("Document access was denied."),
    InvalidProfile("Invalid, oversized or unsupported profile."),
    InvalidProfileFields("Invalid profile fields."),
    MissingProfileFields("Required profile fields are missing."),
    PickerUnavailable("The system document picker is unavailable."),
    ProfilesNotLoaded("Could not load profiles"),
    ProfileTooLargeToExport("This profile exceeds the portable file limit and cannot be exported."),
    ExportInterrupted("Export was interrupted. Choose Export again; the destination may be empty."),
    ExportIncomplete("Could not finish export. The destination may be incomplete; saved profiles are unchanged."),
    ExportDenied("Export access was denied. Saved profiles are unchanged."),
    ProfilesNotSaved("Could not save profiles. The previously committed configuration remains active."),
    InvalidProfileName("Check the name or successor profile. Names must contain %1\$s–%2\$s characters."),
    ProfileGone("This profile no longer exists. Reopen Profiles."),

    // Equalizer audio.
    AudioPermissionRequired("Audio permission required"),
    AudioVisualizationUnsupported("Audio visualization is not supported on this device"),
    AudioCaptureUnavailable("Audio capture is unavailable. Retry from Settings."),
    AudioConfigurationUnsupported("Audio capture configuration is not supported"),
    AudioCaptureFailed("Could not start audio capture"),
    MicrophoneSilenced("Microphone access is silenced by Android"),
    PlaybackCaptureFailed("Playback capture could not start"),
    PlaybackConsentExpired("Playback capture needs fresh consent"),
    AudioServiceFailed("Audio service could not start"),
    PlaybackAltNeedsAndroid10("Playback Alt requires Android 10 or newer"),
    PlaybackConsentRequired("Playback capture consent required"),
    MicrophoneRetry("Open Settings and retry to enable microphone capture"),
    AudioServiceRetry("Audio service could not start. Retry from Settings."),
    AudioNeedsPanel("Audio is captured only while the panel shows it"),

    // Web addresses and requests.
    NotWebAddress("Not a valid web address"),
    StartWithHttp("Start with http:// or https://"),
    EnterHostName("Enter a host name"),
    EnterWebAddress("Enter a web address."),
    ResponseTooLarge("Response too large"),
    TimedOut("Timed out"),
    HttpStatus("HTTP %1\$s"),
    TooManyRedirects("Too many redirects"),
    NoNetworkConnection("No network connection"),
    HostNotFound("Host not found"),
    ConnectionFailed("Connection failed"),
    SecureConnectionFailed("Secure connection failed"),
    NetworkError("Network error"),

    // Home Assistant.
    NotEntityId("Not a Home Assistant entity ID."),
    NotStateList("Not a Home Assistant state list."),
    NotEntity("Not a Home Assistant entity."),
    EntityUnavailable("Entity unavailable."),
    StateUnknown("State unknown."),
    NoSuchAttribute("No such attribute."),
    AttributeEmpty("Attribute is empty."),
    EnterServerAddress("Enter the server address"),
    AddressWithoutUser("Enter the address without a user name"),
    AddressWithoutQuery("Enter the address without ? or #"),
    PasteToken("Paste a long-lived access token"),
    NotToken("Not an access token"),
    HomeAssistantNotSetUp("Home Assistant is not set up."),
    TokenRejected("Access token rejected."),
    NotFoundOnServer("Not found on the server."),
    ChooseEntity("Choose an entity."),

    // Reading a custom source.
    SourceUnbound("Source is unbound; choose a source."),
    ReaderUnavailable("Custom source reader unavailable."),
    SourceTimedOut("Custom source did not answer in time."),
    SourceFailed("Custom source failed."),
    SourceSensorOff("Source sensor is off."),
    RecipeMissing("Recipe missing."),
    RecipeValid("Recipe valid; Apply does not read."),
    DerivedByMonitor("Derived sources are read by the monitor."),
    ProcessByShellLink("Process sources are read through Shell Link."),
    NetworkByApp("Network sources are read by the app."),
    ChooseProgram("Choose a program."),
    ShellLinkUnavailable("Shell Link is not available in this process."),
    ShellLinkFailed("%1\$s: %2\$s"),
    ShellLinkTimedOut("Shell Link did not answer in time."),
    ShellLinkReadFailed("Shell Link read failed: %1\$s"),
    WorkerDeadline("Custom source exceeded its deadline; worker quarantined."),
    WorkerResponse("Invalid worker response."),
    WorkerConnection("Worker connection failed."),
    WorkerStopped("Custom worker stopped or exceeded its deadline."),
    WorkerBindingInvalidated("Worker binding invalidated; reopen the app."),
    WorkerBindingUnavailable("Worker binding unavailable."),
    WorkerNotStarted("Could not start custom worker."),
    WorkerDenied("Android denied the custom worker."),
    Cancelled("Cancelled."),
    AccessDenied("Access denied while reading; choose the source again or retry."),
    ReadFailed("Reading failed (error %1\$s); retry or choose the source again."),
    SourceUnreadable("Source unavailable, invalid UTF-8 or unreadable document."),
    NotAllowedAttribute("Not an allowed proc/sys attribute."),
    UnsupportedSysfsLayout("Unsupported sysfs layout."),
    NotRegularAttribute("Source is not a regular attribute."),
    SourceChanged("Source changed while opening."),
    NoProgress("Source returned no data."),
    SelectDocument("Select one document."),
    DocumentDisappeared("Document disappeared."),
    VirtualDocument("Virtual documents are unsupported."),
    DocumentMetadata("Document details unavailable."),
    DocumentNotOpened("Document could not be opened."),
    NotRegularDocument("Pipes and non-regular documents are unsupported."),
    ;

    /** How many arguments [english] takes. */
    val arity: Int = Regex("%(\\d+)\\\$s").findAll(english).maxOfOrNull { it.groupValues[1].toInt() } ?: 0

    operator fun invoke(vararg args: Any) = Problem(this, args.toList())
}
