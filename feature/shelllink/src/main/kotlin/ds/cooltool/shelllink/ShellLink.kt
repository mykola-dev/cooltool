package ds.cooltool.shelllink

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.ProblemKind
import ds.cooltool.metrics.ShellCommand
import ds.cooltool.metrics.ShellReader
import ds.cooltool.metrics.ShellRequest
import ds.cooltool.metrics.ShellResult
import io.github.muntashirakon.adb.AdbPairingRequiredException
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

enum class ShellLinkPhase { Unsupported, NotPaired, Pairing, Stopped, Starting, Running }

/** One line of what the phase means, for the Shell Link entry in Advanced. */
@get:androidx.annotation.StringRes
val ShellLinkPhase.summary: Int get() = when (this) {
    ShellLinkPhase.Unsupported -> R.string.phase_unsupported
    ShellLinkPhase.NotPaired -> R.string.phase_not_paired
    ShellLinkPhase.Pairing -> R.string.phase_pairing
    ShellLinkPhase.Stopped -> R.string.phase_stopped
    ShellLinkPhase.Starting -> R.string.phase_starting
    ShellLinkPhase.Running -> R.string.phase_running
}

data class ShellLinkState(
    val phase: ShellLinkPhase,
    /** The last failure, in words a user can act on. */
    val error: String? = null,
    val autostart: Boolean = true,
    val developerOptions: Boolean = false,
    val hideStatusBar: Boolean = false,
    val statusBarBusy: Boolean = false,
    val statusBarError: String? = null,
)

/**
 * Shell Link: pairs with the phone's own adbd over Wireless debugging and keeps a `shell`-UID
 * helper running for sensors ordinary apps cannot read. See docs/shell-link.md.
 */
class ShellLink(context: Context, internal val scope: CoroutineScope, private val openApp: () -> Intent) : ShellReader {
    private val app = context.applicationContext
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(app, File)
    private val notifications = ShellLinkNotifications(app, openApp)
    private val lifecycle = Mutex()
    /** The single helper connection: built-in reads go ahead of queued program runs. */
    private val io = LightFirstLock()
    private var client: ShellLinkClient? = savedClient()
    private var pairingJob: Job? = null
    private val pairingPort = MutableStateFlow<Int?>(null)

    val supported = Build.VERSION.SDK_INT >= 30

    private val mutableState = MutableStateFlow(ShellLinkState(
        phase = when {
            !supported -> ShellLinkPhase.Unsupported
            !paired -> ShellLinkPhase.NotPaired
            else -> ShellLinkPhase.Stopped
        },
        autostart = prefs.boolean(KeyAutostart, true),
        developerOptions = developerOptions(),
        hideStatusBar = prefs.boolean(KeyHideStatusBar, false),
    ))
    val state: StateFlow<ShellLinkState> = mutableState.asStateFlow()
    override val running: StateFlow<Boolean> = mutableState.map { it.phase == ShellLinkPhase.Running }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val paired get() = prefs.boolean(KeyPaired, false) && ShellLinkAdb.hasIdentity(app)
    val canWriteSecureSettings get() =
        app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun developerOptions() =
        Settings.Global.getInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    private fun wirelessDebugging() = Settings.Global.getInt(app.contentResolver, AdbWifiEnabled, 0) == 1
    private fun setWirelessDebugging(on: Boolean) = try {
        Settings.Global.putInt(app.contentResolver, AdbWifiEnabled, if (on) 1 else 0)
    } catch (_: SecurityException) { false }

    /**
     * Re-reads system switches and whether a helper from an earlier app process still answers.
     * A helper that is gone (app update, reboot, killed) is started again when Automatic reconnect is on.
     */
    fun refresh() {
        mutableState.update { it.copy(developerOptions = developerOptions()) }
        if (!supported) return
        scope.launch(Dispatchers.IO) {
            val alive = lifecycle.withLock {
                val alive = ping()
                lastProbe = System.currentTimeMillis()
                mutableState.update {
                    when {
                        alive -> it.copy(phase = ShellLinkPhase.Running, error = null)
                        it.phase == ShellLinkPhase.Running -> it.copy(phase = if (paired) ShellLinkPhase.Stopped else ShellLinkPhase.NotPaired)
                        else -> it
                    }
                }
                if (alive) syncStatusBar()
                alive
            }
            if (!alive && reconnects && mutableState.value.phase == ShellLinkPhase.Stopped) start()
        }
    }

    /** An explicit Stop holds until the next Start or reboot. */
    private val reconnects get() = paired && prefs.boolean(KeyAutostart, true) && !prefs.boolean(KeyStoppedByUser, false)
    @Volatile private var lastProbe = 0L

    init {
        // While stopped, check now and then whether a helper answers (one started by an earlier
        // app process); otherwise queue an automatic reconnect. One loopback ping a minute.
        if (supported) scope.launch(Dispatchers.IO) {
            while (true) {
                delay(ProbeMillis)
                probe()
            }
        }
    }

    private suspend fun probe() {
        val now = System.currentTimeMillis()
        if (!paired || now - lastProbe < ProbeMillis || mutableState.value.phase != ShellLinkPhase.Stopped) return
        lastProbe = now
        val alive = lifecycle.withLock { ping() }
        if (alive) {
            mutableState.update { if (it.phase == ShellLinkPhase.Stopped) it.copy(phase = ShellLinkPhase.Running, error = null) else it }
            lifecycle.withLock { syncStatusBar() }
        }
        else if (reconnects) ShellLinkStartJob.schedule(app, keepPending = true)
    }

    override suspend fun read(request: ShellRequest): ShellResult = exchange(request.wire, light = true)

    override suspend fun run(command: ShellCommand): ShellResult = exchange(ShellLinkWire.RunPrefix + command.line, light = false)

    private suspend fun exchange(line: String, light: Boolean): ShellResult {
        if (mutableState.value.phase != ShellLinkPhase.Running) return ShellResult.NotRunning
        return withContext(Dispatchers.IO) {
            io.withLock(light) {
                val current = client ?: return@withLock ShellResult.NotRunning
                try {
                    ShellResult.Text(current.request(line))
                } catch (error: ShellLinkError) {
                    ShellResult.Failed(if (error.timedOut) ProblemKind.ShellLinkTimedOut() else ProblemKind.ShellLinkReadFailed(error.message.orEmpty()), if (error.timedOut) Brief.Timeout else Brief.IoError)
                } catch (_: java.net.SocketTimeoutException) {
                    // The helper did not answer within the client limit; the connection is in an unknown state.
                    current.close()
                    ShellResult.Failed(ProblemKind.ShellLinkTimedOut(), Brief.Timeout)
                } catch (_: IOException) {
                    current.close()
                    helperLost()
                    ShellResult.NotRunning
                }
            }
        }
    }

    /** The helper stopped answering (reboot, update, killed): restart it automatically when allowed. */
    private fun helperLost() {
        Timber.w("Shell Link helper stopped answering")
        mutableState.update { if (it.phase == ShellLinkPhase.Running) it.copy(phase = ShellLinkPhase.Stopped) else it }
        if (reconnects) ShellLinkStartJob.schedule(app, keepPending = true)
    }

    fun setAutostart(enabled: Boolean) {
        prefs.edit { put(KeyAutostart, enabled) }
        mutableState.update { it.copy(autostart = enabled) }
    }

    /** Device-local intent, independent of panel profiles and Run on startup. */
    fun setHideStatusBar(hidden: Boolean) {
        if (!supported || mutableState.value.statusBarBusy) return
        mutableState.update { it.copy(statusBarBusy = true, statusBarError = null) }
        scope.launch(Dispatchers.IO) {
            lifecycle.withLock {
                // Persist intent before IO so a lost reply can be reconciled on reconnect.
                if (!prefs.commit { put(KeyHideStatusBar, hidden) }) {
                    mutableState.update { it.copy(statusBarBusy = false, statusBarError = app.getString(R.string.status_bar_not_saved)) }
                    return@withLock
                }
                mutableState.update { it.copy(hideStatusBar = hidden) }
                syncStatusBar()
            }
        }
    }

    /** Called with the lifecycle lock, also after helper reconnect and app resume. */
    private suspend fun syncStatusBar() {
        if (mutableState.value.phase != ShellLinkPhase.Running) {
            mutableState.update { it.copy(statusBarBusy = false) }
            return
        }
        mutableState.update { it.copy(statusBarBusy = true) }
        val error = io.withLock {
            try {
                val current = client ?: throw IOException("Helper unavailable")
                current.request(if (mutableState.value.hideStatusBar) ShellLinkWire.HideStatusBar else ShellLinkWire.RestoreStatusBar,
                    ShellLinkWire.ControlTimeoutMillis)
                null
            } catch (_: IOException) {
                Timber.w("Shell Link status bar operation failed")
                app.getString(R.string.status_bar_failed)
            }
        }
        mutableState.update { it.copy(statusBarBusy = false, statusBarError = error) }
    }

    /**
     * Step 1 of pairing: listen for the pairing service and post the code notification. The user
     * then opens Wireless debugging › Pair device with pairing code and types the code into it.
     */
    fun startPairing() {
        if (!supported) return
        pairingJob?.cancel()
        pairingPort.value = null
        offBeforePairing = !wirelessDebugging()
        mutableState.update { it.copy(phase = ShellLinkPhase.Pairing, error = null) }
        notifications.askForCode(null)
        pairingJob = scope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(PairingWindowMillis) {
                    adbPorts(app, AdbService.Pairing).collect { pairingPort.value = it }
                }
            } finally {
                if (mutableState.value.phase == ShellLinkPhase.Pairing) cancelPairing()
            }
        }
    }

    fun cancelPairing() {
        offBeforePairing = false
        pairingJob?.cancel()
        pairingJob = null
        notifications.cancel()
        mutableState.update {
            if (it.phase == ShellLinkPhase.Pairing) it.copy(phase = if (paired) ShellLinkPhase.Stopped else ShellLinkPhase.NotPaired)
            else it
        }
    }

    /** Step 2 of pairing: the six digits from the notification. Everything after this is automatic. */
    fun submitPairingCode(code: String) {
        val digits = code.filter(Char::isDigit)
        scope.launch(Dispatchers.IO) {
            notifications.progress(app.getString(R.string.pairing_progress))
            val port = withTimeoutOrNull(20_000) { pairingPort.filterNotNull().first() }
            if (port == null) {
                notifications.askForCode(app.getString(R.string.pairing_not_found))
                return@launch
            }
            val ok = try {
                ShellLinkAdb.load(app).use { it.pair(ShellLinkAdb.Loopback, port, digits) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.w(error, "Shell Link pairing failed")
                false
            }
            if (!ok) {
                notifications.askForCode(app.getString(R.string.pairing_failed))
                return@launch
            }
            prefs.edit { put(KeyPaired, true) }
            pairingJob?.cancel()
            pairingJob = null
            mutableState.update { it.copy(phase = ShellLinkPhase.Stopped, error = null) }
            notifications.progress(app.getString(R.string.paired_starting))
            if (start()) notifications.done(app.getString(R.string.running_done)) else notifications.done(mutableState.value.error ?: app.getString(R.string.did_not_start))
        }
    }

    /** Connects through Wireless debugging and starts the helper. True when it is running. */
    suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (!supported) return@withLock false
            if (ping()) {
                mutableState.update { it.copy(phase = ShellLinkPhase.Running, error = null) }
                syncStatusBar()
                return@withLock true
            }
            if (!paired) {
                mutableState.update { it.copy(phase = ShellLinkPhase.NotPaired) }
                return@withLock false
            }
            mutableState.update { it.copy(phase = ShellLinkPhase.Starting, error = null) }
            prefs.edit { remove(KeyStoppedByUser) }
            val error = try {
                launchHelper()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Timber.w(failure, "Shell Link start failed")
                app.getString(R.string.start_failed, failure.javaClass.simpleName)
            }
            mutableState.update {
                when {
                    error == null -> it.copy(phase = ShellLinkPhase.Running, error = null)
                    !paired -> it.copy(phase = ShellLinkPhase.NotPaired, error = error)
                    else -> it.copy(phase = ShellLinkPhase.Stopped, error = error)
                }
            }
            if (error == null) syncStatusBar()
            error == null
        }
    }

    /**
     * Wireless debugging is turned off again only when Shell Link found it off: off before this
     * start, or off before the pairing this start directly follows. One the user had on stays on.
     */
    @Volatile private var offBeforePairing = false

    /** Null on success, otherwise the user-facing reason. */
    private suspend fun launchHelper(): String? {
        val wasOn = wirelessDebugging()
        val turnOff = !wasOn || offBeforePairing
        offBeforePairing = false
        if (!wasOn && !(canWriteSecureSettings && setWirelessDebugging(true))) {
            return app.getString(R.string.wireless_debugging_off)
        }
        try {
            val port = findAdbPort(app, AdbService.Connect, 30_000)
                ?: return if (!wasOn && !wirelessDebugging()) {
                    // Android keeps it off until the user allows this Wi-Fi network.
                    app.getString(R.string.wireless_debugging_allow)
                } else app.getString(R.string.wireless_debugging_unreachable)
            val token = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            val helperPort = ServerSocket(0, 1, InetAddress.getByName(ShellLinkAdb.Loopback)).use { it.localPort }
            val apk = app.applicationInfo.sourceDir
            val stateDirectory = "/data/local/tmp/${app.packageName}-shell-link"
            // Saved before the launch: if this process dies before the helper answers (an update,
            // a force stop), the next start can still reach that helper instead of orphaning it.
            prefs.edit { put(KeyHelperPort, helperPort); put(KeyToken, token) }
            ShellLinkAdb.load(app).use { adb ->
                try {
                    if (!adb.connect(ShellLinkAdb.Loopback, port)) return app.getString(R.string.wireless_debugging_refused)
                } catch (_: AdbPairingRequiredException) {
                    prefs.edit { put(KeyPaired, false) }
                    return app.getString(R.string.trust_lost)
                }
                if (!canWriteSecureSettings) {
                    adb.shell("pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}")
                }
                adb.shell(
                    // A helper of this package that no saved token reaches (its starter died before
                    // saving it) still holds the owner lock and would block the new one forever: end it.
                    // SIGTERM runs its shutdown hook, which restores the status bar.
                    "for p in $(pgrep -f ${ShellLinkHelper::class.java.name}); do " +
                    "tr '\\0' '\\n' < /proc/${'$'}p/environ 2>/dev/null | grep -qx 'COOLTOOL_STATE_DIR=$stateDirectory' && kill ${'$'}p; done; " +
                    "CLASSPATH='$apk' COOLTOOL_TOKEN=$token COOLTOOL_PORT=$helperPort COOLTOOL_APK='$apk' " +
                    "COOLTOOL_STATE_DIR=$stateDirectory " +
                    "setsid app_process /system/bin ${ShellLinkHelper::class.java.name} </dev/null >/dev/null 2>&1 & " +
                    // Closing the shell stream hangs up its process group; give setsid time to detach first.
                    "for i in 1 2 3 4 5 6 7 8 9 10; do sleep 0.5; " +
                    "grep -q ':$(printf %04X $helperPort) ' /proc/net/tcp /proc/net/tcp6 2>/dev/null && break; done")
            }
            val candidate = ShellLinkClient(helperPort, token)
            val started = withTimeoutOrNull(8_000) {
                while (true) {
                    if (io.withLock { runCatching { candidate.request(ShellRequest.Ping, 1_000) }.isSuccess }) break
                    delay(200)
                }
                true
            } ?: false
            if (!started) {
                candidate.close()
                return app.getString(R.string.helper_silent)
            }
            io.withLock {
                client?.close()
                client = candidate
            }
            return null
        } finally {
            // Wireless debugging is only needed to start the helper; leave it as the user had it.
            if (turnOff && canWriteSecureSettings) setWirelessDebugging(false)
        }
    }

    /** Stops the helper. Pairing is kept, so Start (or the next boot) needs no new code. */
    fun stop() {
        scope.launch(Dispatchers.IO) {
            lifecycle.withLock {
                if (!stopHelper()) {
                    mutableState.update { it.copy(error = app.getString(R.string.stop_failed)) }
                    return@withLock
                }
                prefs.edit { remove(KeyToken); remove(KeyHelperPort); put(KeyStoppedByUser, true) }
                mutableState.update { it.copy(phase = if (paired) ShellLinkPhase.Stopped else ShellLinkPhase.NotPaired, error = null) }
            }
        }
    }

    /** Stops the helper and deletes CoolTool's ADB key; the phone's paired-device entry stays until removed there. */
    fun forget() {
        scope.launch(Dispatchers.IO) {
            lifecycle.withLock {
                if (!stopHelper()) {
                    mutableState.update { it.copy(error = app.getString(R.string.forget_failed)) }
                    return@withLock
                }
                ShellLinkAdb.forget(app)
                prefs.edit { remove(KeyToken); remove(KeyHelperPort); put(KeyPaired, false) }
                mutableState.update { it.copy(phase = if (supported) ShellLinkPhase.NotPaired else ShellLinkPhase.Unsupported, error = null) }
            }
        }
    }

    private suspend fun stopHelper(): Boolean = io.withLock {
        val current = client ?: return@withLock true
        try {
            current.request(ShellRequest.Stop, ShellLinkWire.ControlTimeoutMillis)
            current.close()
            client = null
            true
        } catch (_: IOException) {
            Timber.w("Shell Link stop or status bar restoration failed")
            false
        }
    }

    /** Called by the boot/update job: start without any user action when autostart is on. */
    internal suspend fun autostart(): Boolean {
        if (!supported || !paired || !prefs.boolean(KeyAutostart, true)) return true
        if (start()) { notifications.cancel(); return true }
        notifications.failed(mutableState.value.error ?: app.getString(R.string.restart_failed))
        return false
    }

    private suspend fun ping(): Boolean = io.withLock {
        val current = client ?: savedClient()?.also { client = it } ?: return@withLock false
        try {
            current.request(ShellRequest.Ping, 1_500).startsWith("shell-link")
        } catch (_: IOException) {
            current.close()
            false
        }
    }

    private fun savedClient(): ShellLinkClient? {
        val token = prefs.string(KeyToken) ?: return null
        val port = (prefs.int(KeyHelperPort) ?: 0).takeIf { it > 0 } ?: return null
        return ShellLinkClient(port, token)
    }

    companion object {
        const val File = "shell_link"
        private const val AdbWifiEnabled = "adb_wifi_enabled"
        private const val KeyPaired = "paired"
        private const val KeyAutostart = "autostart"
        private const val KeyHideStatusBar = "hide_status_bar"
        private const val KeyStoppedByUser = "stopped_by_user"
        private const val KeyToken = "token"
        private const val KeyHelperPort = "helper_port"
        const val PairingWindowMillis = 10 * 60_000L
        const val ProbeMillis = 60_000L
    }
}

/** Implemented by the Application so receivers and jobs reach the single [ShellLink]. */
interface ShellLinkHost {
    val shellLink: ShellLink
}
