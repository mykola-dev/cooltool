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
import io.github.muntashirakon.adb.AdbAuthenticationFailedException
import io.github.muntashirakon.adb.AdbPairingRequiredException
import androidx.core.app.NotificationManagerCompat
import java.io.IOException
import java.net.ConnectException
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

enum class ShellLinkPhase { NotPaired, Pairing, Stopped, Starting, Running }

/** What Connect did: started the helper, began Wireless debugging pairing, or failed (see the state error). */
enum class ConnectOutcome { Running, Pairing, Failed }

/** One line of what the phase means, for the Shell Link entry in Advanced. */
@get:androidx.annotation.StringRes
val ShellLinkPhase.summary: Int get() = when (this) {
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
 * Shell Link: connects to the device's own adbd and keeps a `shell`-UID helper running for
 * sensors ordinary apps cannot read. ADB on loopback port 5555 is tried first (the user allows
 * CoolTool's key once); otherwise Wireless debugging, paired with a code. See docs/shell-link.md.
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

    /** Wireless debugging (pairing with a code) exists from Android 11; port 5555 works on every version. */
    val pairingSupported = Build.VERSION.SDK_INT >= 30

    private val mutableState = MutableStateFlow(ShellLinkState(
        phase = if (paired) ShellLinkPhase.Stopped else ShellLinkPhase.NotPaired,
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

    private fun usbDebugging() = Settings.Global.getInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    /**
     * With USB and Wireless debugging both off Android stops adbd, and the helper dies with it
     * (it cannot leave adbd's cgroup). USB debugging does not depend on Wi-Fi, so it is what keeps
     * the helper alive. True when this call turned it on; Stop and Forget turn it off again.
     */
    private suspend fun turnOnUsbDebugging(): Boolean {
        if (usbDebugging() || !canWriteSecureSettings) return false
        // Saved first: if this process dies in between, Stop still restores it.
        prefs.edit { put(KeyUsbDebuggingOurs, true) }
        val accepted = try {
            Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 1)
        } catch (_: SecurityException) { false }
        // adbd may restart on a new port; connecting before it settles would lose the helper.
        if (accepted) delay(UsbSettleMillis)
        if (accepted && usbDebugging()) return true
        Timber.w("Shell Link could not turn on USB debugging")
        prefs.edit { remove(KeyUsbDebuggingOurs) }
        return false
    }

    /** Turns USB debugging off again if Shell Link turned it on. */
    private fun restoreUsbDebugging() {
        if (!prefs.boolean(KeyUsbDebuggingOurs, false)) return
        try {
            Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0)
        } catch (_: SecurityException) {
            Timber.w("Shell Link could not restore USB debugging")
        }
        prefs.edit { remove(KeyUsbDebuggingOurs) }
    }

    /**
     * Re-reads system switches and whether a helper from an earlier app process still answers.
     * A helper that is gone (app update, reboot, killed) is started again when Automatic reconnect is on.
     */
    fun refresh() {
        mutableState.update { it.copy(developerOptions = developerOptions()) }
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
        scope.launch(Dispatchers.IO) {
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
        if (mutableState.value.statusBarBusy) return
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
        if (!pairingSupported) return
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

    /**
     * The one setup action: ADB on port 5555 when it is open (Android asks the user to allow
     * CoolTool's key), otherwise pairing through Wireless debugging, where there is one.
     */
    suspend fun connect(): ConnectOutcome = withContext(Dispatchers.IO) {
        if (adbPortOpen()) return@withContext if (start(interactive = true)) ConnectOutcome.Running else ConnectOutcome.Failed
        if (paired && pairingSupported && start()) return@withContext ConnectOutcome.Running
        val error = when {
            !pairingSupported -> app.getString(R.string.adb_port_closed)
            !NotificationManagerCompat.from(app).areNotificationsEnabled() -> app.getString(R.string.pairing_needs_notifications)
            else -> null
        }
        if (error != null) {
            mutableState.update { it.copy(error = error) }
            return@withContext ConnectOutcome.Failed
        }
        startPairing()
        ConnectOutcome.Pairing
    }

    /** ADB listening on loopback port 5555 (`adb tcpip 5555`, or a TV's Network debugging). */
    private fun adbPortOpen(): Boolean = try {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(ShellLinkAdb.Loopback, ShellLinkAdb.TcpPort), 500); true }
    } catch (_: IOException) { false }

    /**
     * Connects and starts the helper. True when it is running. [interactive]: the user is
     * present, so an unknown key waits for Android's Allow debugging dialog instead of failing.
     */
    suspend fun start(interactive: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (ping()) {
                mutableState.update { it.copy(phase = ShellLinkPhase.Running, error = null) }
                syncStatusBar()
                return@withLock true
            }
            val tcp = adbPortOpen()
            if (!paired && !tcp) {
                mutableState.update { it.copy(phase = ShellLinkPhase.NotPaired) }
                return@withLock false
            }
            mutableState.update { it.copy(phase = ShellLinkPhase.Starting, error = null) }
            prefs.edit { remove(KeyStoppedByUser) }
            val error = try {
                if (!tcp) launchOverWireless().let { error ->
                    // A key Android allowed on port 5555 may not be paired: the port is what to restore.
                    if (error != null && prefs.string(KeyTransport) == TransportTcp) app.getString(R.string.adb_port_closed) else error
                }
                // A key paired through Wireless debugging that port 5555 does not take yet: use the pairing.
                else launchOverTcp(interactive)?.let { tcpError ->
                    if (!interactive && pairingSupported && prefs.string(KeyTransport) == TransportWireless) launchOverWireless()
                    else tcpError
                }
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

    /** Through ADB on port 5555. Null on success, otherwise the user-facing reason. */
    private suspend fun launchOverTcp(interactive: Boolean): String? {
        offBeforePairing = false
        val helper = ShellLinkAdb.load(app, if (interactive) AllowWaitSeconds else 10L).use { adb ->
            adb.setThrowOnUnauthorised(!interactive)
            val connected = try {
                adb.connect(ShellLinkAdb.Loopback, ShellLinkAdb.TcpPort)
            } catch (_: AdbAuthenticationFailedException) {
                false
            }
            if (!connected) return app.getString(if (interactive) R.string.adb_not_allowed else R.string.adb_allow_needed)
            // Android accepted the key: it now works like a paired one.
            prefs.edit { put(KeyPaired, true); put(KeyTransport, TransportTcp) }
            launchHelperWith(adb)
        }
        return awaitHelper(helper)
    }

    /** Through Wireless debugging. Null on success, otherwise the user-facing reason. */
    private suspend fun launchOverWireless(): String? {
        if (!pairingSupported) return app.getString(R.string.adb_port_closed)
        val wasOn = wirelessDebugging()
        val turnOff = !wasOn || offBeforePairing
        offBeforePairing = false
        var usbTurnedOn = turnOnUsbDebugging()
        var started = false
        try {
            if (!wasOn && !(canWriteSecureSettings && setWirelessDebugging(true))) {
                return app.getString(R.string.wireless_debugging_off)
            }
            var launch = connectOverWireless(wasOn)
            if (launch is WirelessLaunch.UsbDebuggingNeeded) {
                // First start: the permission to change it was granted only over this connection.
                usbTurnedOn = turnOnUsbDebugging()
                launch = connectOverWireless(wasOn, launchAnyway = true)
            }
            val error = when (launch) {
                is WirelessLaunch.Launched -> awaitHelper(launch.helper)
                is WirelessLaunch.Failed -> launch.error
                WirelessLaunch.UsbDebuggingNeeded -> app.getString(R.string.helper_silent)
            }
            started = error == null
            return error
        } finally {
            // Wireless debugging is only needed to start the helper; leave it as the user had it,
            // unless it is all that keeps adbd, and so the helper, alive.
            if (turnOff && canWriteSecureSettings && (!started || usbDebugging())) setWirelessDebugging(false)
            if (!started && usbTurnedOn) restoreUsbDebugging()
        }
    }

    private sealed interface WirelessLaunch {
        class Launched(val helper: ShellLinkClient) : WirelessLaunch
        class Failed(val error: String) : WirelessLaunch
        /** Connected and permitted, but USB debugging is off: turn it on, then connect again. */
        data object UsbDebuggingNeeded : WirelessLaunch
    }

    private suspend fun connectOverWireless(wasOn: Boolean, launchAnyway: Boolean = false): WirelessLaunch {
        val port = findAdbPort(app, AdbService.Connect, 30_000)
            ?: return WirelessLaunch.Failed(if (!wasOn && !wirelessDebugging()) {
                // Android keeps it off until the user allows this Wi-Fi network.
                app.getString(R.string.wireless_debugging_allow)
            } else app.getString(R.string.wireless_debugging_unreachable))
        return ShellLinkAdb.load(app).use { adb ->
            try {
                if (!adb.connect(ShellLinkAdb.Loopback, port)) return WirelessLaunch.Failed(app.getString(R.string.wireless_debugging_refused))
            } catch (_: AdbPairingRequiredException) {
                // Allowed on port 5555 only: still trusted there, so keep it.
                if (prefs.string(KeyTransport) != TransportTcp) prefs.edit { put(KeyPaired, false) }
                return WirelessLaunch.Failed(app.getString(R.string.trust_lost))
            }
            prefs.edit { put(KeyTransport, TransportWireless) }
            grantSecureSettings(adb)
            if (!launchAnyway && !usbDebugging() && canWriteSecureSettings) WirelessLaunch.UsbDebuggingNeeded
            else WirelessLaunch.Launched(launchHelperWith(adb))
        }
    }

    private fun grantSecureSettings(adb: ShellLinkAdb) {
        if (!canWriteSecureSettings) {
            adb.shell("pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}")
        }
    }

    /** Grants the settings permission and launches the helper over a connected [adb]; its client, not yet answering. */
    private fun launchHelperWith(adb: ShellLinkAdb): ShellLinkClient {
        val token = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val helperPort = ServerSocket(0, 1, InetAddress.getByName(ShellLinkAdb.Loopback)).use { it.localPort }
        val apk = app.applicationInfo.sourceDir
        val stateDirectory = "/data/local/tmp/${app.packageName}-shell-link"
        // Saved before the launch: if this process dies before the helper answers (an update,
        // a force stop), the next start can still reach that helper instead of orphaning it.
        prefs.edit { put(KeyHelperPort, helperPort); put(KeyToken, token) }
        grantSecureSettings(adb)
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
        return ShellLinkClient(helperPort, token)
    }

    /** Waits for the helper just launched to answer, then makes it the connection. */
    private suspend fun awaitHelper(candidate: ShellLinkClient): String? {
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
                restoreUsbDebugging()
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
                prefs.edit { remove(KeyTransport) }
                restoreUsbDebugging()
                mutableState.update { it.copy(phase = ShellLinkPhase.NotPaired, error = null) }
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
        } catch (_: ConnectException) {
            // Nothing listens on its port: the helper is already gone. Only a hidden status bar
            // still needs one, because the next helper restores it from the journal.
            if (prefs.boolean(KeyHideStatusBar, false)) return@withLock false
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
        if (!paired || !prefs.boolean(KeyAutostart, true)) return true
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
        /** Shell Link turned USB debugging on, so Stop and Forget turn it off. */
        private const val KeyUsbDebuggingOurs = "usb_debugging_ours"
        private const val UsbSettleMillis = 2_000L
        private const val KeyToken = "token"
        private const val KeyHelperPort = "helper_port"
        /** How the last start reached adbd: decides whether the automatic start waits for Wi-Fi. */
        internal const val KeyTransport = "transport"
        internal const val TransportTcp = "tcp"
        private const val TransportWireless = "wireless"
        /** How long Connect waits for the user to answer Allow debugging. */
        private const val AllowWaitSeconds = 60L
        const val PairingWindowMillis = 10 * 60_000L
        const val ProbeMillis = 60_000L
    }
}

/** Implemented by the Application so receivers and jobs reach the single [ShellLink]. */
interface ShellLinkHost {
    val shellLink: ShellLink
}
