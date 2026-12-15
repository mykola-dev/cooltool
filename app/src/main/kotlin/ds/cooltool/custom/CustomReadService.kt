package ds.cooltool.custom

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import ds.cooltool.metrics.*
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * App-private ordinary-UID worker. Only its single executor touches providers/files/regex.
 * Main-looper watchdog terminates this process, not the UI process, after the same 10 seconds the reader waits.
 */
open class CustomReadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var busy = false
    private var readStage = "open"
    private val stopWorker = Runnable { Process.killProcess(Process.myPid()) }
    private val cache = object : LinkedHashMap<CustomRecipe, CompiledRecipe>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CustomRecipe, CompiledRecipe>?) = size > 8
    }
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
            Abort -> { main.post(stopWorker); true }
            Read -> {
                val reply = message.replyTo ?: return@Handler true
                if (busy) return@Handler true
                busy = true
                val request = Bundle(message.data)
                main.postDelayed(stopWorker, CustomSourceKind.Attribute.timeoutMillis)
                executor.execute {
                    val result = try { execute(request) }
                    catch (error: SecurityException) { Bundle().apply {
                        putProblem("permission", ProblemKind.AccessDenied())
                        putString("brief", Brief.Permission)
                        if (ds.cooltool.BuildConfig.DEBUG) putString("diagnostic", error.message?.take(400))
                    } }
                    catch (error: android.system.ErrnoException) { Bundle().apply {
                        val key = if (error.errno == OsConstants.EACCES || error.errno == OsConstants.EPERM) "permission" else "error"
                        putProblem(key, if (key == "permission") ProblemKind.AccessDenied() else ProblemKind.ReadFailed(error.errno))
                        putString("brief", if (key == "permission") Brief.Permission else Brief.IoError)
                    } }
                    catch (error: IllegalArgumentException) { Bundle().apply {
                        putProblem("error", error.problem)
                        putString("brief", (error as? ProblemException)?.brief ?: Brief.Invalid)
                    } }
                    catch (_: Exception) { Bundle().apply {
                        putProblem("error", ProblemKind.SourceUnreadable())
                        putString("brief", Brief.IoError)
                    } }
                    main.post {
                        main.removeCallbacks(stopWorker)
                        busy = false
                        try { reply.send(Message.obtain(null, Result).apply { data = result }) }
                        catch (_: RemoteException) { stopWorker.run() }
                    }
                }
                true
            }
            else -> false
        }
    })
    override fun onBind(intent: Intent) = messenger.binder
    override fun onUnbind(intent: Intent): Boolean {
        // A disconnected client may have cancelled. Never leave its blocking operation behind.
        if (busy) main.post(stopWorker)
        return false
    }
    override fun onDestroy() {
        main.removeCallbacks(stopWorker)
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun execute(request: Bundle): Bundle {
        val json = requireNotNull(request.getString("recipe"))
        require(json.length <= 4096)
        val recipe = CustomRecipeCodec.decode(Json.parseToJsonElement(json).jsonObject)
        val compiled = cache[recipe] ?: CompiledRecipe(recipe).also { cache[recipe] = it }
        if (request.getBoolean("validate")) return Bundle().apply { putBoolean("valid", true) }
        val binding = CustomBinding(recipe.sourceKind, requireNotNull(request.getString("location")))
        val bytes = when (binding.kind) {
            CustomSourceKind.Attribute -> readAttribute(binding.location)
            CustomSourceKind.Document -> readDocument(binding.location)
            // Shell Link runs programs; CustomReader never sends them to this worker.
            CustomSourceKind.Process -> throw ProblemException(ProblemKind.ProcessByShellLink(), Brief.Unsupported)
            // Likewise web addresses: the app reads them, so the worker never touches the network.
            CustomSourceKind.Http, CustomSourceKind.HomeAssistant ->
                throw ProblemException(ProblemKind.NetworkByApp(), Brief.Unsupported)
            CustomSourceKind.Derived -> throw ProblemException(ProblemKind.DerivedByMonitor(), Brief.Unsupported)
        }
        val result = try { compiled.evaluate(bytes) } catch (error: RecipeFailure) {
            return Bundle().apply {
                putProblem("error", error.problem)
                putString("brief", error.brief)
                putString("raw", error.raw)
                putInt("start", error.matchStart); putInt("end", error.matchEnd)
                putGroups(error.groups)
                error.extracted?.let { putString("extracted", it) }
                putSteps(error.stepOutputs)
            }
        }
        return Bundle().apply {
            putLong("at", SystemClock.elapsedRealtime())
            when (val value = result.value) {
                is MetricValue.Number -> putDouble("number", value.value)
                is MetricValue.Label -> putString("label", value.text)
                else -> throw ProblemException(ProblemKind.UnsupportedResult(), Brief.Unsupported)
            }
            putString("raw", result.raw)
            putInt("start", result.matchStart); putInt("end", result.matchEnd)
            putGroups(result.groups)
            putString("extracted", result.extracted)
            putSteps(result.stepOutputs)
            if (recipe.valueKind == CustomValueKind.Number) putString("numericInput", result.finalText().trim(' ', '\t', '\r', '\n'))
        }
    }

    /** Later steps' outputs; a step that did not match is marked in "stepMatched", not by a null. */
    private fun Bundle.putSteps(outputs: List<String?>) {
        putStringArrayList("steps", ArrayList(outputs.map { it.orEmpty() }))
        putBooleanArray("stepMatched", outputs.map { it != null }.toBooleanArray())
    }

    /** Groups by index; one that did not take part is marked in "groupMatched", not by a null. */
    private fun Bundle.putGroups(groups: List<String?>) {
        putStringArrayList("groups", ArrayList(groups.map { it.orEmpty() }))
        putBooleanArray("groupMatched", groups.map { it != null }.toBooleanArray())
    }

    /** The problem for people under "problem"; [key] keeps its English text for diagnostics. */
    private fun Bundle.putProblem(key: String, problem: Problem) {
        putString(key, problem.english)
        putString("problem", problem.encode())
    }

    private fun readAttribute(logical: String): ByteArray {
        readStage = "canonicalization"
        need(CustomPaths.allowed(logical), Brief.Invalid) { ProblemKind.NotAllowedAttribute() }
        val canonical = File(logical).canonicalPath
        val accepted = when {
            logical.startsWith("/proc/") -> canonical == logical
            logical.startsWith("/sys/devices/") -> canonical == logical
            else -> {
                val familyTail = logical.removePrefix("/sys/class/")
                canonical.startsWith("/sys/devices/") && canonical.endsWith("/$familyTail")
            }
        }
        need(accepted, Brief.Unsupported) { ProblemKind.UnsupportedSysfsLayout() }
        val closeOnExec = if (Build.VERSION.SDK_INT >= 27) OsConstants.O_CLOEXEC else 0
        readStage = "open"
        val fd = Os.open(canonical, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or
            closeOnExec or OsConstants.O_NOFOLLOW, 0)
        try {
            // API 26 exposes neither O_CLOEXEC nor fcntlInt publicly. This worker
            // never forks/executes children; the descriptor is owned/closed below.
            readStage = "descriptor verification"
            need(OsConstants.S_ISREG(Os.fstat(fd).st_mode), Brief.Unsupported) { ProblemKind.NotRegularAttribute() }
            ParcelFileDescriptor.dup(fd).use { duplicate ->
                need(Os.readlink("/proc/self/fd/${duplicate.fd}") == canonical, Brief.IoError) { ProblemKind.SourceChanged() }
            }
            // Descriptor target is checked before any byte is consumed. Length zero is not EOF.
            readStage = "read"
            val bytes = ByteArray(4097)
            var count = 0
            while (count < bytes.size) {
                val n = Os.read(fd, bytes, count, bytes.size - count)
                if (n == 0) break
                need(n > 0, Brief.IoError) { ProblemKind.NoProgress() }
                count += n
            }
            need(count <= 4096, Brief.TooLarge) { ProblemKind.SourceTooLarge(4096) }
            return bytes.copyOf(count)
        } finally {
            Os.close(fd)
        }
    }

    private fun readDocument(location: String): ByteArray {
        readStage = "document validation"
        val uri = Uri.parse(location)
        need(uri.scheme == "content" && DocumentsContract.isDocumentUri(this, uri), Brief.Unbound) { ProblemKind.SelectDocument() }
        readStage = "document metadata"
        contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use {
            need(it.moveToFirst(), Brief.IoError) { ProblemKind.DocumentDisappeared() }
            need(it.getInt(0) and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT == 0, Brief.Unsupported) { ProblemKind.VirtualDocument() }
        } ?: throw ProblemException(ProblemKind.DocumentMetadata(), Brief.IoError)
        readStage = "document open"
        val descriptor = contentResolver.openFileDescriptor(uri, "r", CancellationSignal())
            ?: throw ProblemException(ProblemKind.DocumentNotOpened(), Brief.IoError)
        descriptor.use {
            need(OsConstants.S_ISREG(Os.fstat(it.fileDescriptor).st_mode), Brief.Unsupported) { ProblemKind.NotRegularDocument() }
            Os.lseek(it.fileDescriptor, 0, OsConstants.SEEK_SET)
            return ParcelFileDescriptor.AutoCloseInputStream(it).use(::readBounded)
        }
    }

    private fun readBounded(input: InputStream): ByteArray {
        val bytes = ByteArray(4097)
        var count = 0
        while (count < bytes.size) {
            val n = input.read(bytes, count, bytes.size - count)
            if (n < 0) break
            need(n > 0, Brief.IoError) { ProblemKind.NoProgress() }
            count += n
        }
        need(count <= 4096, Brief.TooLarge) { ProblemKind.SourceTooLarge(4096) }
        return bytes.copyOf(count)
    }

    companion object {
        const val Read = 1
        const val Result = 2
        const val Abort = 3
    }
}

class CustomReadServiceSecond : CustomReadService()
