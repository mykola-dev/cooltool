package ds.cooltool.overlay

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.Activity
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import timber.log.Timber
import ds.cooltool.access.runtime.MicrophoneAccess
import ds.cooltool.access.runtime.OverlayAccess
import ds.cooltool.metrics.hasAudio
import ds.cooltool.metrics.EqualizerFrame
import ds.cooltool.metrics.EqualizerSource
import ds.cooltool.metrics.EqualizerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class PanelService : Service() {
    private val graph get() = application as PanelDependencies
    private val main = Handler(Looper.getMainLooper())
    private var promoted = false
    private var microphoneType = false
    private var projectionType = false
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private fun endProjection(stop: Boolean = true) {
        val previous = projection
        projection = null
        graph.panelControl.reportProjection(false)
        if (previous != null) {
            projectionCallback?.let(previous::unregisterCallback)
            projectionCallback = null
            if (stop) previous.stop()
            audioRevision.value++
        }
        if (promoted && projectionType) promote(microphoneType, false)
    }
    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioVisible = MutableStateFlow(false)
    private val audioRevision = MutableStateFlow(0)

    override fun onCreate() {
        super.onCreate()
        audioScope.launch {
            combine(graph.panelAppearance, audioVisible, audioRevision) { style, visible, revision ->
                AudioSession(style.equalizerSource.takeIf { style.hasAudio }, visible, revision,
                    if (style.equalizerSource == EqualizerSource.PlaybackAlt) style.equalizerPlaybackFftSize else style.equalizerFftSize,
                    style.equalizerMillis.toLong())
            }.distinctUntilChanged().collectLatest { (source, visible, _, fftSize, intervalMillis) ->
                // Clear only what this service published: an app screen may own the capture now.
                val owned = graph.panelControl.serviceAudio.value
                graph.panelControl.reportServiceAudio(source != null && visible)
                if (source == null && owned) graph.panelControl.reportEqualizer(EqualizerFrame())
                if (source != EqualizerSource.PlaybackAlt || !visible) endProjection()
                if (source == null) {
                    if (promoted && microphoneType) promote(false)
                    return@collectLatest
                }
                if (!visible) return@collectLatest
                if (!MicrophoneAccess.check(this@PanelService).granted) {
                    endProjection()
                    graph.panelControl.reportEqualizer(EqualizerFrame(source, EqualizerState.PermissionRequired,
                        problem = ds.cooltool.metrics.ProblemKind.AudioPermissionRequired()))
                    return@collectLatest
                }
                if (source == EqualizerSource.PlaybackAlt && (Build.VERSION.SDK_INT < 29 || projection == null)) {
                    graph.panelControl.reportEqualizer(EqualizerFrame(source,
                        if (Build.VERSION.SDK_INT < 29) EqualizerState.Unavailable else EqualizerState.PermissionRequired,
                        problem = if (Build.VERSION.SDK_INT < 29) ds.cooltool.metrics.ProblemKind.PlaybackAltNeedsAndroid10() else ds.cooltool.metrics.ProblemKind.PlaybackConsentRequired()))
                    return@collectLatest
                }
                try {
                    promote(source == EqualizerSource.Microphone, source == EqualizerSource.PlaybackAlt)
                } catch (_: SecurityException) {
                    graph.panelControl.reportEqualizer(EqualizerFrame(source, EqualizerState.Unavailable,
                        problem = ds.cooltool.metrics.ProblemKind.MicrophoneRetry()))
                    return@collectLatest
                } catch (_: IllegalStateException) {
                    graph.panelControl.reportEqualizer(EqualizerFrame(source, EqualizerState.Unavailable,
                        problem = ds.cooltool.metrics.ProblemKind.AudioServiceRetry()))
                    return@collectLatest
                }
                if (graph.panelControl.equalizer.value.let { it.source != source || it.state == EqualizerState.Off })
                    graph.panelControl.reportEqualizer(EqualizerFrame(source, EqualizerState.Waiting))
                val session = currentCoroutineContext()
                EqualizerCapture(this@PanelService).run(source, fftSize, intervalMillis, projection) { frame ->
                    if (session.isActive && audioVisible.value) graph.panelControl.reportEqualizer(frame)
                }
            }
        }
    }
    private var watchingAccess = false
    private var watchingScreen = false
    private var watchingDisplay = false
    private var window: PanelWindow? = null
    private var terminalState = PanelState.Off
    private val recovery = PanelRecoveryLoop(
        post = { task, delay -> main.postDelayed(task, delay); Unit },
        cancel = { main.removeCallbacks(it) },
        isInteractive = { getSystemService(PowerManager::class.java).isInteractive },
        reconcile = ::reconcileWindow,
    )

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = recovery.signal()
    }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = recovery.signal()
        override fun onDisplayRemoved(displayId: Int) = recovery.signal()
        override fun onDisplayChanged(displayId: Int) = recovery.signal()
    }
    private val accessWatcher = AppOpsManager.OnOpChangedListener { _, _ ->
        main.post { recovery.signal() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Timber.d("Panel service command received")
        if (intent?.action == STOP) {
            graph.panelControl.recordStop()
            finish(PanelState.Off, animate = true)
            return START_NOT_STICKY
        }
        if (intent?.action == START_PROJECTION &&
            intent.getIntExtra(PROJECTION_STOP_REVISION, -1) != graph.panelControl.stopRevision) {
            if (!promoted) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == REFRESH_NOTIFICATION && !promoted) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            if (!promoted) {
                if (graph.panelControl.state.value != PanelState.Stopping)
                    graph.panelControl.report(PanelState.Starting)
                promote()
                if (graph.panelControl.state.value == PanelState.Stopping) {
                    finish(PanelState.Off)
                    return START_NOT_STICKY
                }
                watchScreenAndAccess()
            } else if (intent?.action == REFRESH_NOTIFICATION) {
                promote()
            }
            recovery.start()
            if (intent?.action == START_PROJECTION) {
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(PROJECTION_DATA)
                if (Build.VERSION.SDK_INT >= 29 && data != null &&
                    intent.getIntExtra(PROJECTION_CODE, Activity.RESULT_CANCELED) == Activity.RESULT_OK) {
                    endProjection()
                    promote(false, true)
                    val session = getSystemService(MediaProjectionManager::class.java)
                        .getMediaProjection(Activity.RESULT_OK, data) ?: throw IllegalStateException()
                    val callback = object : MediaProjection.Callback() {
                        override fun onStop() { if (projection === session) endProjection(stop = false) }
                    }
                    session.registerCallback(callback, main)
                    projectionCallback = callback
                    projection = session
                    graph.panelControl.reportProjection(true)
                    audioRevision.value++
                }
            }
            if (intent?.action == REFRESH_AUDIO) audioRevision.value++
        } catch (_: SecurityException) {
            Timber.w("System rejected foreground panel setup")
            finish(if (OverlayAccess.check(this).granted) PanelState.StartFailed else PanelState.PermissionRequired)
        } catch (_: IllegalStateException) {
            Timber.w("Foreground panel setup failed in its current state")
            finish(PanelState.StartFailed)
        }
        // Restart only an already requested foreground session. Explicit Stop
        // remains NOT_STICKY, and there is no boot receiver or persisted autostart.
        return if (promoted) START_STICKY else START_NOT_STICKY
    }

    private fun promote(microphone: Boolean = microphoneType, mediaProjection: Boolean = projectionType) {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            // Minimal: folded away at the bottom of the shade. Android may keep a foreground
            // service's channel at Low; an existing channel only drops if the user never changed it.
            NotificationChannel(CHANNEL, getString(R.string.panel_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val home = PendingIntent.getActivity(this, 0, graph.openHomeIntent(), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 0, Intent(this, PanelService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_panel)
            .setContentTitle(getString(R.string.panel_running))
            .setContentIntent(home)
            // Swipeable where Android allows it (14+); the panel keeps running when it is swiped.
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .addAction(0, getString(R.string.panel_stop), stop)
            .build()
        ServiceCompat.startForeground(
            this, 1, notification,
            (if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0) or
                (if (microphone && Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                (if (mediaProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0),
        )
        microphoneType = microphone
        projectionType = mediaProjection
        promoted = true
    }

    private fun watchScreenAndAccess() {
        ContextCompat.registerReceiver(
            this, screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }, ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        watchingScreen = true
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, main)
        watchingDisplay = true
        getSystemService(AppOpsManager::class.java)
            .startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, accessWatcher)
        watchingAccess = true
    }

    private fun reconcileWindow() {
        if (!promoted || graph.panelControl.state.value == PanelState.Stopping) return
        if (!OverlayAccess.check(this).granted) {
            finish(PanelState.PermissionRequired)
            return
        }
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        graph.monitor.setInteractive(interactive)
        if (!interactive || locked) {
            audioVisible.value = false
            graph.panelControl.report(PanelState.Suspended)
            return
        }
        if (window?.isAttached == true) {
            audioVisible.value = true
            graph.panelControl.report(PanelState.Attached)
            return
        }
        if (window != null) {
            Timber.w("Panel host was detached; replacing it")
            detachWindow()
        }
        graph.panelControl.report(PanelState.Starting)
        try {
            val host = PanelWindow(this, graph.monitor.panel, graph.panelControl.equalizer,
                graph.panelPositions, graph.panelAppearance,
                graph.panelControl::reportSpace,
                onEntranceReady = {
                    if (graph.panelControl.state.value == PanelState.Starting ||
                        graph.panelControl.state.value == PanelState.Suspended) {
                        graph.panelControl.report(PanelState.Attached)
                    }
                },
            ) {
                recoverWindow()
            }
            window = host
            host.attach()
            audioVisible.value = true
        } catch (_: WindowManager.BadTokenException) {
            Timber.w("Window manager rejected the panel token")
            recoverWindow()
        } catch (_: WindowManager.InvalidDisplayException) {
            Timber.w("Panel display is no longer available")
            recoverWindow()
        } catch (_: SecurityException) {
            Timber.w("Window manager denied overlay access")
            recoverWindow()
        }
    }

    private fun recoverWindow() {
        if (!promoted || graph.panelControl.state.value == PanelState.Stopping) return
        if (!OverlayAccess.check(this).granted) {
            finish(PanelState.PermissionRequired)
            return
        }
        // A stale token/display or failed relayout does not cancel the user's
        // running session. The recovery loop retries with a fresh window context.
        detachWindow()
        graph.panelControl.report(PanelState.Suspended)
    }

    private fun detachWindow() {
        audioVisible.value = false
        if (graph.panelControl.serviceAudio.value) graph.panelControl.reportEqualizer(EqualizerFrame())
        window?.close()
        window = null
    }

    private fun release() {
        endProjection()
        graph.monitor.setInteractive(true)
        recovery.stop()
        detachWindow()
        if (watchingDisplay) {
            getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
            watchingDisplay = false
        }
        if (watchingScreen) {
            unregisterReceiver(screenReceiver)
            watchingScreen = false
        }
        if (watchingAccess) {
            getSystemService(AppOpsManager::class.java).stopWatchingMode(accessWatcher)
            watchingAccess = false
        }
        if (promoted) {
            promoted = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun finish(state: PanelState, animate: Boolean = false) {
        audioVisible.value = false
        terminalState = state
        graph.panelControl.report(PanelState.Stopping)
        val host = window
        if (animate && host != null) {
            host.animateOut {
                release()
                stopSelf()
            }
        } else {
            release()
            stopSelf()
        }
    }

    override fun onDestroy() {
        audioScope.cancel()
        graph.panelControl.reportServiceAudio(false)
        release()
        graph.panelControl.report(terminalState)
        super.onDestroy()
    }

    internal companion object {
        private const val CHANNEL = PanelNotificationChannel
        const val STOP = "ds.cooltool.overlay.STOP"
        const val REFRESH_AUDIO = "ds.cooltool.overlay.REFRESH_AUDIO"
        const val REFRESH_NOTIFICATION = "ds.cooltool.overlay.REFRESH_NOTIFICATION"
        const val START_PROJECTION = "ds.cooltool.overlay.START_PROJECTION"
        const val PROJECTION_CODE = "projection_code"
        const val PROJECTION_DATA = "projection_data"
        const val PROJECTION_STOP_REVISION = "projection_stop_revision"
    }
}

private data class AudioSession(
    val source: EqualizerSource?, val visible: Boolean, val revision: Int, val fftSize: Int, val intervalMillis: Long,
)

/** The panel's notification channel; Auto-dismiss hides notifications on it. */
const val PanelNotificationChannel = "live_panel"
