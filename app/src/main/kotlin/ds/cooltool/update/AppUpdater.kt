package ds.cooltool.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import ds.cooltool.BuildConfig
import ds.cooltool.CoolToolApplication
import ds.cooltool.preferences.PreferenceFile
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import timber.log.Timber

/** One published GitHub release with the APK built for this installation's ABI. */
internal data class AppRelease(val version: String, val notes: String, val apkUrl: String, val apkSize: Long, val sha256: String?)

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    /** [progress] is 0–1. */
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
    data class Failed(val release: AppRelease) : UpdateState
}

internal enum class UpdateMessage { UpToDate, CheckFailed, InstallFailed }

/**
 * Release builds only ([BuildConfig.SELF_UPDATE]): checks the repository's latest GitHub release,
 * offers it in a dialog, downloads the APK of the installed ABI and hands it to Android's package
 * installer, which asks the user and accepts only the same signing key. See docs/self-update.md.
 */
internal class AppUpdater(private val context: Context) {
    private val prefs = PreferenceFile.of(context, File)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val mutable = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = mutable.asStateFlow()
    private val mutableEnabled = MutableStateFlow(prefs.boolean(KeyEnabled, true))
    /** Advanced › Check for updates. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()
    private val mutableMessages = MutableSharedFlow<UpdateMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<UpdateMessage> = mutableMessages

    val available: Boolean get() = BuildConfig.SELF_UPDATE && abi != null

    fun setEnabled(on: Boolean) {
        prefs.edit { put(KeyEnabled, on) }
        mutableEnabled.value = on
    }

    /** On opening settings: at most every [Interval], never a skipped version. */
    fun checkAutomatically() {
        if (!available || !enabled.value || job?.isActive == true || mutable.value != UpdateState.Idle) return
        val last = prefs.long(KeyLastCheck) ?: 0L
        val now = System.currentTimeMillis()
        if (now - last in 0 until Interval) return
        job = scope.launch {
            val release = try { latest() } catch (e: IOException) {
                Timber.w(e, "Update check failed"); return@launch
            }
            prefs.edit { put(KeyLastCheck, now) }
            if (release != null && release.version != prefs.string(KeySkipped)) mutable.value = UpdateState.Available(release)
        }
    }

    /** The menu's Check for updates: offers even a skipped version. */
    fun checkNow() {
        if (!available || job?.isActive == true) return
        mutable.value = UpdateState.Checking
        job = scope.launch {
            val release = try { latest() } catch (e: IOException) {
                Timber.w(e, "Update check failed")
                mutable.value = UpdateState.Idle
                mutableMessages.tryEmit(UpdateMessage.CheckFailed)
                return@launch
            }
            prefs.edit { put(KeyLastCheck, System.currentTimeMillis()) }
            mutable.value = if (release != null) UpdateState.Available(release) else UpdateState.Idle
            if (release == null) mutableMessages.tryEmit(UpdateMessage.UpToDate)
        }
    }

    fun skip(release: AppRelease) {
        prefs.edit { put(KeySkipped, release.version) }
        dismiss()
    }

    /** Closes the dialog; a running download stops. */
    fun dismiss() {
        job?.cancel()
        mutable.value = UpdateState.Idle
    }

    fun update(release: AppRelease) {
        if (job?.isActive == true && mutable.value is UpdateState.Downloading) return
        mutable.value = UpdateState.Downloading(release, 0f)
        job = scope.launch {
            try {
                val apk = download(release)
                install(apk)
                mutable.value = UpdateState.Idle
            } catch (e: IOException) {
                Timber.w(e, "Update download or install failed")
                mutable.value = UpdateState.Failed(release)
            } catch (e: SecurityException) {
                Timber.w(e, "Update install was refused")
                mutable.value = UpdateState.Failed(release)
            }
        }
    }

    internal fun installFinished(success: Boolean) {
        if (!success) mutableMessages.tryEmit(UpdateMessage.InstallFailed)
    }

    private val abi: String? get() = BuildConfig.RELEASE_ABI.ifEmpty {
        Build.SUPPORTED_ABIS.firstOrNull { it in Abis }.orEmpty()
    }.takeIf { it.isNotEmpty() }

    /** The latest release when it is newer than this build and has this ABI's APK. */
    private fun latest(): AppRelease? {
        val connection = open(LatestUrl)
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return null // No release yet.
                else -> throw IOException("Release lookup returned ${connection.responseCode}")
            }
            val text = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MaxResponseBytes) throw IOException("Release response too large")
                }
                out.toString("UTF-8")
            }
            return parseRelease(text, BuildConfig.VERSION_NAME, "cooltool-$abi.apk")
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun download(release: AppRelease): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val target = File(directory, "cooltool.apk")
        val connection = open(release.apkUrl)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Download returned ${connection.responseCode}")
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        if (copied > release.apkSize) throw IOException("Download is larger than announced")
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        mutable.value = UpdateState.Downloading(release, copied.toFloat() / release.apkSize)
                    }
                }
            }
            if (copied != release.apkSize) throw IOException("Download is incomplete")
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && !hash.equals(release.sha256, ignoreCase = true)) throw IOException("Download checksum mismatch")
            return target
        } finally {
            connection.disconnect()
        }
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("cooltool.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val status = PendingIntent.getBroadcast(context, id, Intent(context, UpdateInstallReceiver::class.java), flags)
            session.commit(status.intentSender)
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TimeoutMillis
        readTimeout = TimeoutMillis
        // GitHub requires a user agent; a generic one identifies nothing about the user.
        setRequestProperty("User-Agent", "CoolTool-Updater")
    }

    companion object {
        const val File = "updates"
        private const val KeyEnabled = "check"
        private const val KeySkipped = "skipped_version"
        private const val KeyLastCheck = "last_check"
        private const val Interval = 6 * 60 * 60 * 1000L
        private const val TimeoutMillis = 15_000
        private const val MaxResponseBytes = 1024 * 1024
        private const val LatestUrl = "https://api.github.com/repos/mykola-dev/cooltool/releases/latest"
        private val Abis = setOf("arm64-v8a", "armeabi-v7a")
        private val json = Json { ignoreUnknownKeys = true }

        /** [text] is the GitHub "latest release" JSON; null when it is not newer than [current] or lacks [assetName]. */
        internal fun parseRelease(text: String, current: String, assetName: String): AppRelease? {
            val root = json.parseToJsonElement(text).jsonObject
            val version = root.string("tag_name")?.removePrefix("v") ?: return null
            if (!isNewer(version, current)) return null
            val asset = root["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it.string("name") == assetName } ?: return null
            val url = asset.string("browser_download_url")?.takeIf { it.startsWith("https://") } ?: return null
            val size = asset["size"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0 } ?: return null
            val sha256 = asset.string("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            return AppRelease(version, root.string("body").orEmpty().trim(), url, size, sha256)
        }

        /** Dotted numeric versions; a suffix such as `-debug` is ignored. Unparseable is never newer. */
        internal fun isNewer(candidate: String, current: String): Boolean {
            fun parts(value: String): List<Int>? = value.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
            val a = parts(candidate) ?: return false
            val b = parts(current) ?: return true
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        private fun JsonObject.string(key: String) =
            this[key]?.jsonPrimitive?.takeIf { it.isString }?.content
    }
}

/** The package installer's result: shows its confirmation screen, or reports a failure. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as CoolToolApplication).updater
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            // Cancelling Android's install screen is the user's choice, not a failure.
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> updater.installFinished(true)
            else -> {
                Timber.w("Update install ended with status %d", intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1))
                updater.installFinished(false)
            }
        }
    }
}
