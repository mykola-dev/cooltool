package ds.cooltool.overlay

import android.content.Context
import android.content.Intent
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import ds.cooltool.metrics.Monitor
import ds.cooltool.metrics.PanelOrientation
import ds.cooltool.metrics.PanelPositions
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PositionTravel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PanelState {
    Off, Starting, Attached, Suspended, Stopping, PermissionRequired, StartFailed,
}

data class PanelSpace(val orientation: PanelOrientation, val travel: PositionTravel,
    val panelWidthPx: Int = 0, val density: Double = 1.0)

/** App-process owner of the actual service state; calls are serialized on main. */
class PanelControl(context: Context) {
    private val app = context.applicationContext
    private val mutableState = MutableStateFlow(PanelState.Off)
    val state = mutableState.asStateFlow()
    private val mutableEqualizer = MutableStateFlow(ds.cooltool.metrics.EqualizerFrame())
    val equalizer = mutableEqualizer.asStateFlow()
    private val mutableProjectionActive = MutableStateFlow(false)
    val projectionActive = mutableProjectionActive.asStateFlow()
    internal fun reportProjection(active: Boolean) { mutableProjectionActive.value = active }
    var stopRevision: Int = 0
        private set
    internal fun recordStop() { stopRevision++ }

    /** A fresh user-approved token goes directly to the service; never persisted or replayed. */
    fun startPlaybackCapture(resultCode: Int, data: Intent, expectedStopRevision: Int) {
        if (expectedStopRevision != stopRevision) return
        try {
            ContextCompat.startForegroundService(app, Intent(app, PanelService::class.java)
                .setAction(PanelService.START_PROJECTION).putExtra(PanelService.PROJECTION_CODE, resultCode)
                .putExtra(PanelService.PROJECTION_STOP_REVISION, expectedStopRevision)
                .putExtra(PanelService.PROJECTION_DATA, data))
        } catch (_: IllegalStateException) {
            reportProjection(false)
            reportEqualizer(ds.cooltool.metrics.EqualizerFrame(ds.cooltool.metrics.EqualizerSource.PlaybackAlt,
                ds.cooltool.metrics.EqualizerState.Unavailable, problem = ds.cooltool.metrics.ProblemKind.PlaybackCaptureFailed()))
        } catch (_: SecurityException) {
            reportProjection(false)
            reportEqualizer(ds.cooltool.metrics.EqualizerFrame(ds.cooltool.metrics.EqualizerSource.PlaybackAlt,
                ds.cooltool.metrics.EqualizerState.PermissionRequired, problem = ds.cooltool.metrics.ProblemKind.PlaybackConsentExpired()))
        }
    }
    internal fun reportEqualizer(frame: ds.cooltool.metrics.EqualizerFrame) { mutableEqualizer.value = frame }
    private val mutableServiceAudio = MutableStateFlow(false)
    /** The panel service owns audio capture (Audio shown on a visible panel); app screens then only read it. */
    val serviceAudio = mutableServiceAudio.asStateFlow()
    internal fun reportServiceAudio(active: Boolean) { mutableServiceAudio.value = active }

    /** Called from a visible Settings action, including after the audio permission result. */
    fun retryEqualizer() {
        if (state.value !in setOf(PanelState.Attached, PanelState.Suspended, PanelState.Starting)) return
        try {
            ContextCompat.startForegroundService(app, Intent(app, PanelService::class.java).setAction(PanelService.REFRESH_AUDIO))
        } catch (_: IllegalStateException) {
            reportEqualizer(mutableEqualizer.value.copy(state = ds.cooltool.metrics.EqualizerState.Unavailable, power = emptyList(), sampleRateHz = 0,
                problem = ds.cooltool.metrics.ProblemKind.AudioServiceFailed()))
        } catch (_: SecurityException) {
            reportEqualizer(mutableEqualizer.value.copy(state = ds.cooltool.metrics.EqualizerState.PermissionRequired, power = emptyList(), sampleRateHz = 0,
                problem = ds.cooltool.metrics.ProblemKind.AudioPermissionRequired()))
        }
    }
    private val mutableSpace = MutableStateFlow<PanelSpace?>(null)
    val space = mutableSpace.asStateFlow()

    @MainThread
    internal fun reportSpace(space: PanelSpace?) { mutableSpace.value = space }

    @MainThread
    fun start() {
        if (state.value !in setOf(PanelState.Off, PanelState.PermissionRequired, PanelState.StartFailed)) return
        report(PanelState.Starting)
        timber.log.Timber.d("Panel start requested")
        try {
            ContextCompat.startForegroundService(app, Intent(app, PanelService::class.java))
        } catch (_: IllegalStateException) {
            report(PanelState.StartFailed)
        } catch (_: SecurityException) {
            report(PanelState.StartFailed)
        }
    }

    @MainThread
    fun stop() {
        recordStop()
        val previous = state.value
        if (previous !in setOf(PanelState.Starting, PanelState.Attached, PanelState.Suspended)) return
        report(PanelState.Stopping)
        // The initial start intent is queued before STOP. The service promotes
        // before honoring Stopping, including a stop during first-frame setup.
        try {
            app.startService(Intent(app, PanelService::class.java).setAction(PanelService.STOP))
        } catch (_: IllegalStateException) {
            if (!app.stopService(Intent(app, PanelService::class.java))) report(PanelState.Off)
        } catch (_: SecurityException) {
            if (!app.stopService(Intent(app, PanelService::class.java))) report(PanelState.Off)
        }
    }

    @MainThread
    fun refreshNotification() {
        if (state.value != PanelState.Attached && state.value != PanelState.Suspended) return
        app.startService(Intent(app, PanelService::class.java).setAction(PanelService.REFRESH_NOTIFICATION))
    }

    /** Reconcile a requested running panel on app resume, rather than trusting a stale UI flag. */
    @MainThread
    fun reconcile() {
        if (state.value !in setOf(PanelState.Starting, PanelState.Attached, PanelState.Suspended)) return
        try {
            ContextCompat.startForegroundService(app, Intent(app, PanelService::class.java))
        } catch (_: IllegalStateException) {
            report(PanelState.StartFailed)
        } catch (_: SecurityException) {
            report(PanelState.StartFailed)
        }
    }

    @MainThread
    internal fun report(state: PanelState) {
        mutableState.value = state
    }
}

interface PanelDependencies {
    val monitor: Monitor
    val panelControl: PanelControl
    val panelPositions: Flow<PanelPositions>
    val panelAppearance: Flow<PanelAppearance>
    fun openHomeIntent(): Intent
}
