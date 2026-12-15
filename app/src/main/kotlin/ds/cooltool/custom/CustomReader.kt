package ds.cooltool.custom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import ds.cooltool.R
import ds.cooltool.engine.SlotPool
import ds.cooltool.text
import ds.cooltool.metrics.*
import java.nio.charset.CharacterCodingException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class CustomPreview(val sample: MetricSample, val details: String = "", val valid: Boolean = false)

/** Shell Link caps a response at 64 KiB; a full buffer may be cut output, which is not a reading. */
private const val ProcessOutputLimit = 524_287

/**
 * Two fixed process slots shared by live sampling and Test; a File or Document read waits for a free one.
 * A timed-out/cancelled slot is quarantined until Android reports binder death.
 * Process sources skip the slots: Shell Link runs the program, bounded by its own timeout,
 * and the recipe (pure, linear-time RE2/J) is evaluated here.
 * Http sources skip them too: [HttpSource] has its own timeouts and size cap, and the response is
 * evaluated here, so the isolated worker never touches the network.
 */
class CustomReader(
    context: Context,
    private val shell: ShellReader? = null,
    homeAssistantSettings: () -> ds.cooltool.homeassistant.HomeAssistantSettings = { ds.cooltool.homeassistant.HomeAssistantSettings() },
) : CustomAcquisition {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val classes = listOf(CustomReadService::class.java, CustomReadServiceSecond::class.java)
    private val slots = SlotPool(classes.size)
    private val httpSource = HttpSource("CoolTool/${ds.cooltool.BuildConfig.VERSION_NAME}", ::online)
    /** The configured Home Assistant server; also used by its settings page and the entity chooser. */
    internal val homeAssistant = ds.cooltool.homeassistant.HomeAssistantClient(httpSource, homeAssistantSettings)

    private fun online(): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return true
        return try {
            manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } catch (_: SecurityException) { true }
    }

    override suspend fun read(sensor: CustomSensor): MetricSample = run(sensor).sample

    suspend fun run(sensor: CustomSensor, validateOnly: Boolean = false): CustomPreview = withContext(Dispatchers.Main.immediate) {
        val recipe = sensor.recipe ?: return@withContext failure(ProblemKind.RecipeMissing(), Brief.Invalid)
        if (recipe.sourceKind == CustomSourceKind.Derived) return@withContext failure(ProblemKind.DerivedByMonitor(), Brief.Unsupported)
        if (!validateOnly && sensor.binding == null) return@withContext failure(ProblemKind.SourceUnbound(), Brief.Unbound)
        if (recipe.sourceKind == CustomSourceKind.Process) return@withContext process(recipe, sensor.binding, validateOnly)
        if (recipe.sourceKind == CustomSourceKind.Http) return@withContext http(recipe, sensor.binding, validateOnly)
        if (recipe.sourceKind == CustomSourceKind.HomeAssistant) return@withContext homeAssistant(recipe, sensor.binding, validateOnly)
        // File and Document reads share two worker processes and wait for a free one instead of failing.
        val slot = slots.acquire()
        suspendCancellableCoroutine { continuation ->
            var remote: Messenger? = null
            var bound = false
            var finished = false
            var quarantined = false
            lateinit var connection: ServiceConnection
            lateinit var deadline: Runnable
            fun finish(preview: CustomPreview, reusable: Boolean) {
                if (finished) return
                finished = true
                main.removeCallbacks(deadline)
                if (reusable) {
                    if (bound) app.unbindService(connection)
                    slots.release(slot)
                } else {
                    quarantined = true
                    try { remote?.send(Message.obtain(null, CustomReadService.Abort)) } catch (_: RemoteException) { }
                    // Deliberately keep the binding/slot until onServiceDisconnected.
                }
                if (continuation.isActive) continuation.resume(preview)
            }
            deadline = Runnable { finish(failure(ProblemKind.WorkerDeadline(), Brief.Timeout), false) }
            val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
                if (message.what == CustomReadService.Result && !finished) {
                    val data = message.data
                    val sample = when {
                        data.containsKey("permission") -> MetricSample.permission(workerProblem(data), data.getString("brief") ?: Brief.Permission)
                        data.containsKey("error") -> MetricSample.unavailable(workerProblem(data), data.getString("brief") ?: Brief.IoError)
                        data.containsKey("number") -> MetricSample.number(data.getDouble("number"), data.getLong("at"))
                        data.containsKey("label") -> MetricSample.label(data.getString("label")!!, data.getLong("at"))
                        data.getBoolean("valid") -> MetricSample.waiting(ProblemKind.RecipeValid())
                        else -> MetricSample.unavailable(ProblemKind.WorkerResponse(), Brief.BadData)
                    }
                    val details = if (data.containsKey("raw")) {
                        val matched = data.getBooleanArray("stepMatched") ?: BooleanArray(0)
                        val steps = data.getStringArrayList("steps").orEmpty().mapIndexed { i, text -> text.takeIf { matched.getOrElse(i) { false } } }
                        val took = data.getBooleanArray("groupMatched") ?: BooleanArray(0)
                        val groups = data.getStringArrayList("groups").orEmpty().mapIndexed { i, text -> text.takeIf { took.getOrElse(i) { false } } }
                        details(data.getString("raw").orEmpty(), data.getInt("start"), data.getInt("end"),
                            groups, data.getString("extracted"), steps,
                            data.getString("numericInput"), sample)
                    } else data.getString("diagnostic").orEmpty()
                    finish(CustomPreview(sample, details, data.getBoolean("valid") || sample.state == SampleState.Ready), true)
                }
                true
            })
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    remote = Messenger(binder)
                    if (finished) {
                        try { remote?.send(Message.obtain(null, CustomReadService.Abort)) } catch (_: RemoteException) { }
                        return
                    }
                    try {
                        remote?.send(Message.obtain(null, CustomReadService.Read).apply {
                            replyTo = reply
                            data = Bundle().apply {
                                putString("recipe", CustomRecipeCodec.encode(recipe).toString())
                                putBoolean("validate", validateOnly)
                                putString("location", sensor.binding?.location)
                            }
                        })
                    } catch (_: RemoteException) { finish(failure(ProblemKind.WorkerConnection(), Brief.IoError), false) }
                }
                override fun onServiceDisconnected(name: ComponentName) {
                    // Binder death is the only timeout/cancellation path that releases a slot.
                    if (bound) { app.unbindService(this); bound = false }
                    slots.release(slot)
                    if (!finished) finish(failure(ProblemKind.WorkerStopped(), Brief.Timeout), true)
                    quarantined = false
                }
                override fun onBindingDied(name: ComponentName) {
                    // An APK replacement may invalidate a binding without proving process death.
                    finish(failure(ProblemKind.WorkerBindingInvalidated(), Brief.IoError), false)
                }
                override fun onNullBinding(name: ComponentName) {
                    finish(failure(ProblemKind.WorkerBindingUnavailable(), Brief.IoError), true)
                }
            }
            try {
                bound = app.bindService(Intent(app, classes[slot]), connection, Context.BIND_AUTO_CREATE)
                if (!bound) finish(failure(ProblemKind.WorkerNotStarted(), Brief.IoError), true)
                else main.postDelayed(deadline, CustomSourceKind.Attribute.timeoutMillis)
            } catch (_: RuntimeException) { finish(failure(ProblemKind.WorkerDenied(), Brief.Permission), true) }
            continuation.invokeOnCancellation {
                main.post {
                    if (!finished) finish(failure(ProblemKind.Cancelled(), Brief.Cancelled), false)
                    else if (quarantined) {
                        try { remote?.send(Message.obtain(null, CustomReadService.Abort)) } catch (_: RemoteException) { }
                    }
                }
            }
        }
    }

    private suspend fun process(recipe: CustomRecipe, binding: CustomBinding?, validateOnly: Boolean): CustomPreview {
        val compiled = try { CompiledRecipe(recipe) } catch (error: IllegalArgumentException) {
            return failure(error.problem, Brief.Invalid)
        }
        if (validateOnly) return CustomPreview(MetricSample.waiting(ProblemKind.RecipeValid()), valid = true)
        val command = binding?.location?.let(ShellCommand::parse) ?: return failure(ProblemKind.ChooseProgram(), Brief.Unbound)
        val reader = shell ?: return failure(ProblemKind.ShellLinkUnavailable(), Brief.NeedsShellLink)
        val output = when (val result = reader.run(command)) {
            is ShellResult.Text -> result.text
            ShellResult.NotRunning -> return CustomPreview(shellLinkRequired())
            is ShellResult.Failed -> return failure(ProblemKind.ShellLinkFailed(command.program.command, result.problem), result.brief)
        }
        return evaluate(compiled, recipe, output.toByteArray(Charsets.UTF_8), ProcessOutputLimit)
    }

    /** One GET; a failure shows only its fixed reason, never the address (it may carry a password). */
    private suspend fun http(recipe: CustomRecipe, binding: CustomBinding?, validateOnly: Boolean): CustomPreview {
        val compiled = try { CompiledRecipe(recipe) } catch (error: IllegalArgumentException) {
            return failure(error.problem, Brief.Invalid)
        }
        if (validateOnly) return CustomPreview(MetricSample.waiting(ProblemKind.RecipeValid()), valid = true)
        val url = binding?.location ?: return failure(ProblemKind.EnterWebAddress(), Brief.Unbound)
        val body = try { httpSource.get(url) } catch (error: HttpFailure) { return failure(error.problem, error.brief) }
        return evaluate(compiled, recipe, body, HttpAddress.MaxBytes)
    }

    /**
     * One entity from the configured server; the state or attribute text goes through the recipe like any
     * source's output. The preview lists the entity and the value instead of regex offsets.
     */
    private suspend fun homeAssistant(recipe: CustomRecipe, binding: CustomBinding?, validateOnly: Boolean): CustomPreview {
        val compiled = try { CompiledRecipe(recipe) } catch (error: IllegalArgumentException) {
            return failure(error.problem, Brief.Invalid)
        }
        if (validateOnly) return CustomPreview(MetricSample.waiting(ProblemKind.RecipeValid()), valid = true)
        val ref = binding?.location?.let(HomeAssistantEntityRef::parse) ?: return failure(ProblemKind.ChooseEntity(), Brief.Unbound)
        val (entity, text) = try {
            val entity = homeAssistant.entity(ref.entityId)
            entity to HomeAssistantStates.value(entity, ref)
        } catch (error: HomeAssistantFailure) { return failure(error.problem, error.brief) }
        val preview = evaluate(compiled, recipe, text.toByteArray(Charsets.UTF_8), DerivedInputLimit)
        val res = app.resources
        return preview.copy(details = buildString {
            append(res.getString(R.string.preview_name, escaped(entity.name)))
            append('\n').append(res.getString(R.string.preview_entity, entity.entityId))
            ref.attribute?.let { append('\n').append(res.getString(R.string.preview_attribute, escaped(it))) }
            append('\n').append(res.getString(R.string.preview_value, escaped(text)))
            if (preview.sample.state != SampleState.Ready) append('\n').append(res.getString(R.string.preview_problem,
                preview.sample.problem?.text(res) ?: preview.sample.reason.orEmpty()))
        })
    }

    /** A Derived recipe on its source's reading, with what each step saw; [input] is the source's latest sample. */
    suspend fun derived(sensor: CustomSensor, input: MetricSample): CustomPreview {
        val recipe = sensor.recipe ?: return failure(ProblemKind.RecipeMissing(), Brief.Invalid)
        val compiled = try { CompiledRecipe(recipe) } catch (error: IllegalArgumentException) {
            return failure(error.problem, Brief.Invalid)
        }
        val text = input.derivedInput() ?: return CustomPreview(MetricSample(input.state,
            reason = input.reason ?: ProblemKind.SourceNoReading().english, problem = input.problem ?: ProblemKind.SourceNoReading(),
            brief = input.brief, missingAccess = input.missingAccess))
        return evaluate(compiled, recipe, text.toByteArray(Charsets.UTF_8), DerivedInputLimit)
    }

    /** The recipe on a source's bytes, as a sample plus what each step saw. */
    private suspend fun evaluate(compiled: CompiledRecipe, recipe: CustomRecipe, bytes: ByteArray, limit: Int): CustomPreview {
        val at = SystemClock.elapsedRealtime()
        return withContext(Dispatchers.Default) {
            try {
                val result = compiled.evaluate(bytes, limit)
                val sample = when (val value = result.value) {
                    is MetricValue.Number -> MetricSample.number(value.value, at)
                    is MetricValue.Label -> MetricSample.label(value.text, at)
                    else -> MetricSample.unavailable(ProblemKind.UnsupportedResult(), Brief.Unsupported)
                }
                CustomPreview(sample, details(result.raw, result.matchStart, result.matchEnd, result.groups, result.extracted,
                    result.stepOutputs, result.finalText().trim(' ', '\t', '\r', '\n').takeIf { recipe.valueKind == CustomValueKind.Number },
                    sample), true)
            } catch (error: RecipeFailure) {
                val sample = MetricSample.unavailable(error.problem, error.brief)
                CustomPreview(sample, details(error.raw, error.matchStart, error.matchEnd, error.groups, error.extracted,
                    error.stepOutputs, null, sample))
            } catch (error: IllegalArgumentException) {
                CustomPreview(MetricSample.unavailable(error.problem, Brief.TooLarge),
                    app.resources.getString(R.string.preview_raw, escaped(String(bytes, Charsets.UTF_8).take(4096))))
            } catch (_: CharacterCodingException) {
                CustomPreview(MetricSample.unavailable(ProblemKind.NotUtf8(), Brief.BadText))
            }
        }
    }

    /** What each step saw and produced, so a broken step is easy to spot. */
    private fun details(raw: String, start: Int, end: Int, groups: List<String?>, extracted: String?,
                        steps: List<String?>, numericInput: String?, sample: MetricSample) = buildString {
        val res = app.resources
        // Long program output stays readable in the preview box; the offsets refer to the whole output.
        append(res.getString(R.string.preview_raw, escaped(raw.take(8_192))))
        append('\n').append(res.getString(R.string.preview_offsets, start, end))
        groups.forEachIndexed { index, text ->
            append("\n\$$index: ").append(text?.let(::escaped) ?: res.getString(R.string.preview_group_missing))
        }
        extracted?.let { append('\n').append(res.getString(R.string.preview_step, 1, escaped(it))) }
        steps.forEachIndexed { index, text ->
            append('\n').append(res.getString(R.string.preview_step, index + 2,
                text?.let(::escaped) ?: res.getString(R.string.preview_step_unchanged)))
        }
        numericInput?.let { append('\n').append(res.getString(R.string.preview_numeric_input, escaped(it))) }
        val result = when (val value = sample.value) {
            is MetricValue.Number -> value.value.toString()
            is MetricValue.Label -> escaped(value.text)
            null -> "—"
            else -> value.toString()
        }
        append('\n').append(res.getString(R.string.preview_result, result))
    }

    private fun failure(problem: Problem, brief: String) = CustomPreview(MetricSample.unavailable(problem, brief))

    /** The problem a worker reply carries; a reply without one is a failed source. */
    private fun workerProblem(data: Bundle): Problem =
        data.getString("problem")?.let(Problem::decode) ?: ProblemKind.SourceFailed()
    private fun escaped(text: String) = buildString {
        text.forEach {
            append(when (it) { '\n' -> "\\n"; '\r' -> "\\r"; '\t' -> "\\t"
                else -> if (it.isISOControl()) "\\u%04x".format(it.code) else it.toString() })
        }
    }
}
