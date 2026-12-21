package ds.cooltool.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.view.animation.AccelerateInterpolator
import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import ds.cooltool.metrics.EqualizerFrame
import ds.cooltool.metrics.PanelOrientation
import ds.cooltool.metrics.PanelPositions
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelSnapshot
import ds.cooltool.metrics.PositionTravel
import ds.cooltool.metrics.anchoredPanelLeft
import ds.cooltool.panel.LivePanel
import ds.cooltool.panel.panelEntranceScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal class PanelWindow(
    context: Context,
    private val snapshots: Flow<PanelSnapshot>,
    private val equalizer: Flow<EqualizerFrame>,
    private val positions: Flow<PanelPositions>,
    private val appearance: Flow<PanelAppearance>,
    private val reportSpace: (PanelSpace?) -> Unit,
    private val onEntranceReady: () -> Unit,
    private val onUpdateFailed: () -> Unit,
) {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val display = displays.getDisplay(Display.DEFAULT_DISPLAY)
        ?: throw WindowManager.InvalidDisplayException("No default display")
    private val displayContext = context.createDisplayContext(display)
    private val windowContext = if (Build.VERSION.SDK_INT >= 30) {
        displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else {
        displayContext
    }
    private val manager = windowContext.getSystemService(WindowManager::class.java)
    private val owner = WindowOwner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var currentPositions = PanelPositions()
    private var positionsReady = false
    private var appearanceReady = false
    private var currentAppearance by mutableStateOf<PanelAppearance?>(null)
    private val currentSnapshot = mutableStateOf(PanelSnapshot())
    private val currentSpectrum = mutableStateOf(EqualizerFrame())
    private var anchoredLeft: Int? = null
    /**
     * True for the frames right after the appearance changed (a profile switch or a style edit):
     * the panel's new size then places it from its stored position again instead of keeping the
     * left edge, which only content reflow (changing readings) should keep.
     */
    private var reanchor = false
    private var reanchorToken = 0
    private var placedPositions: PanelPositions? = null
    private var placedOrientation: PanelOrientation? = null
    private var pendingWidth: Int? = null
    private var attached = false
    val isAttached: Boolean get() = attached && host.isAttachedToWindow
    private var listening = false
    private var lastInsets: WindowInsets? = null
    private var cachedSpace: PanelSpace? = null
    private var availablePanelWidth by mutableIntStateOf(0)
    private var statusBarHeightPx by mutableIntStateOf(0)
    private val place = Runnable { placeWindow() }
    private var exitCompletion: Runnable? = null
    private var motion: ValueAnimator? = null
    private var glide: ValueAnimator? = null
    private var glideToX = 0
    private var glideToY = 0
    private var entrance: ViewTreeObserver.OnPreDrawListener? = null
    private var entranceStarted = false
    private val motionDuration = 175L
    private val entranceStart = Runnable {
        if (attached && exitCompletion == null) startEntranceMotion()
    }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == display.displayId) invalidateSpace()
        }
    }
    private val view = ComposeView(windowContext).apply {
        alpha = 0f
        scaleX = 0f
        scaleY = 0f
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                pivotX = (r - l) / 2f
                pivotY = (b - t) / 2f
                invalidateSpace()
            }
        }
        setOnApplyWindowInsetsListener { _, insets ->
            if (lastInsets != insets) {
                lastInsets = insets
                invalidateSpace()
            }
            insets
        }
        setContent {
            currentAppearance?.let { loadedStyle -> MaterialTheme {
                LivePanel(currentSnapshot, currentSpectrum, compact = true, appearance = loadedStyle,
                    availableWidthPx = availablePanelWidth.takeIf { it > 0 },
                    statusBarHeightPx = statusBarHeightPx,
                    onWidthRequest = ::resizeWindow)
            } }
        }
    }
    // View animations are applied by a parent when drawing a child, not by
    // WindowManager to its root. Keep the Compose surface inside a plain host.
    private val host = object : FrameLayout(windowContext) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            // ViewRoot measures before its initial WindowManager relayout. Supply
            // measured geometry here, rather than moving an already-created
            // surface from a placeholder position in a later pre-draw.
            placeWindow(view.measuredWidth, view.measuredHeight)
        }
    }.apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        clipChildren = false
        clipToPadding = false
        addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
        ))
    }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        windowAnimations = 0
        title = "CoolTool live panel"
        if (Build.VERSION.SDK_INT >= 30) {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            // Older WindowManager versions otherwise constrain overlays to the
            // navigation-bar frame. Our own normalized travel keeps the panel
            // on-screen; this flag does not raise it above System UI.
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun attach() {
        timber.log.Timber.d("Panel window attach started")
        // Prime already-loaded editor flows before the first composition, instead
        // of measuring an empty surface and collecting its style on a later frame.
        scope.launch {
            appearance.collect {
                currentAppearance = it
                appearanceReady = true
                reanchorAfterStyleChange()
                updateTouchBypass(it.bypassTouches)
                schedulePlacement()
            }
        }
        scope.launch {
            positions.collect {
                currentPositions = it
                positionsReady = true
                schedulePlacement()
            }
        }
        scope.launch { snapshots.collect { currentSnapshot.value = it } }
        scope.launch { equalizer.collect { currentSpectrum.value = it } }
        // Give natural-width content its screen cap on its very first measure.
        // Travel still needs to be calculated again with the actual panel size.
        calculateSpace(view.resources.displayMetrics.density.toDouble())
        updateTouchBypass(currentAppearance?.bypassTouches ?: true)
        manager.addView(host, params)
        timber.log.Timber.d("Panel window attached")
        attached = true
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        displays.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        listening = true
        schedulePlacement()
        val beforeDraw = object : ViewTreeObserver.OnPreDrawListener {
            private var firstTraversal = true
            override fun onPreDraw(): Boolean {
                if (firstTraversal) {
                    timber.log.Timber.d("Panel first layout ready")
                    firstTraversal = false
                }
                // Cancel hidden draws, not layout: submitting each invisible surface
                // still incurs a renderer/compositor round trip before the next pass.
                if (!positionsReady || !appearanceReady || view.width == 0 || view.height == 0) return false
                // WindowManager applies position/width on a later traversal. Keep the
                // first surface invisible until placement has survived that traversal.
                val oldX = params.x
                val oldY = params.y
                val oldGravity = params.gravity
                placeWindow()
                if (oldX != params.x || oldY != params.y || oldGravity != params.gravity ||
                    host.isLayoutRequested || view.isLayoutRequested) {
                    host.postInvalidateOnAnimation()
                    return false
                }
                // updateViewLayout above requests another traversal. Once that
                // traversal has no pending layout/position change, draw immediately;
                // another identical frame adds latency without proving presentation.
                host.viewTreeObserver.removeOnPreDrawListener(this)
                timber.log.Timber.d("Panel entrance ready")
                entrance = null
                view.pivotX = view.width / 2f
                view.pivotY = view.height / 2f
                if (exitCompletion != null || !attached) return true
                if (!ValueAnimator.areAnimatorsEnabled()) {
                    view.scaleX = 1f
                    view.scaleY = 1f
                    view.alpha = 1f
                    onEntranceReady()
                    cachedSpace?.let(reportSpace)
                } else {
                    // A first surface submission can stall longer than the entire
                    // animation. Draw/cache a tiny real panel first, then start the
                    // clock after submission, not while preparing that first frame.
                    if (host.isHardwareAccelerated) view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    applyEntranceProgress(.05f)
                    if (Build.VERSION.SDK_INT >= 29 && host.isHardwareAccelerated) {
                        // Some display transitions never deliver the commit callback.
                        // Do not leave a valid attached panel permanently tiny/hidden.
                        host.postDelayed(entranceStart, 1_000L)
                        host.viewTreeObserver.registerFrameCommitCallback {
                            host.post(entranceStart)
                        }
                    } else {
                        host.postOnAnimation(entranceStart)
                    }
                }
                return true
            }
        }
        entrance = beforeDraw
        host.viewTreeObserver.addOnPreDrawListener(beforeDraw)
    }

    private fun applyEntranceProgress(progress: Float) {
        val scale = panelEntranceScale(progress)
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = (progress / .3f).coerceIn(0f, 1f)
    }

    private fun startEntranceMotion() {
        if (entranceStarted || !attached || exitCompletion != null) return
        entranceStarted = true
        host.removeCallbacks(entranceStart)
        timber.log.Timber.d("Panel entrance motion started after first draw")
        motion = ValueAnimator.ofFloat(.05f, 1f).apply {
            duration = motionDuration
            interpolator = LinearInterpolator()
            addUpdateListener { applyEntranceProgress(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
            start()
        }
        onEntranceReady()
        cachedSpace?.let(reportSpace)
    }

    fun animateOut(finished: () -> Unit) {
        if (!attached || !ValueAnimator.areAnimatorsEnabled()) {
            finished()
            return
        }
        if (exitCompletion != null) return
        motion?.cancel()
        val initialScale = view.scaleX
        val initialAlpha = view.alpha
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = motionDuration
            interpolator = AccelerateInterpolator()
            addUpdateListener {
                val remaining = 1f - (it.animatedValue as Float)
                view.scaleX = initialScale * remaining
                view.scaleY = initialScale * remaining
                view.alpha = initialAlpha * remaining
            }
            start()
        }
        // Teardown is bounded even if the display stops producing frames.
        val completion = Runnable { exitCompletion = null; finished() }
        exitCompletion = completion
        view.postDelayed(completion, motionDuration)
    }

    /** Re-anchors placements until the new style has been composed, measured and placed (two frames). */
    private fun reanchorAfterStyleChange() {
        val token = ++reanchorToken
        reanchor = true
        host.postOnAnimation { host.postOnAnimation { if (reanchorToken == token) reanchor = false } }
    }

    private fun schedulePlacement() {
        if (!attached) return
        view.removeCallbacks(place)
        view.postOnAnimation(place)
    }

    private fun invalidateSpace() {
        cachedSpace = null
        schedulePlacement()
    }

    @Suppress("DEPRECATION") // Display.getRealSize is the API 26–29 full-display fallback.
    private fun calculateSpace(
        density: Double, panelWidth: Int = view.width, panelHeight: Int = view.height,
    ): PanelSpace {
        val width: Int
        val height: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = manager.currentWindowMetrics
            width = metrics.bounds.width()
            height = metrics.bounds.height()
        } else {
            val size = Point().also(display::getRealSize)
            width = size.x
            height = size.y
        }
        // Insets dispatched to a 1 dp overlay are clipped to that window. Read the full
        // display's status bar so returning to Auto cannot inherit its previous tiny size.
        val statusInset = if (Build.VERSION.SDK_INT >= 30) manager.maximumWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top else 0
        val statusResource = view.resources.getIdentifier("status_bar_height", "dimen", "android")
        statusBarHeightPx = statusInset.takeIf { it > 0 }
            ?: statusResource.takeIf { it != 0 }?.let { view.resources.getDimensionPixelSize(it) }?.takeIf { it > 0 }
            ?: (24 * density).roundToInt()
        val orientation = if (width > height) PanelOrientation.Landscape else PanelOrientation.Portrait
        availablePanelWidth = width
        val travel = PositionTravel.within(width / density, height / density, panelWidth / density, panelHeight / density)
        return PanelSpace(orientation, travel, panelWidth, density)
    }

    private fun placeWindow(panelWidth: Int = view.width, panelHeight: Int = view.height) {
        if (!attached || !positionsReady || !appearanceReady || panelWidth == 0 || panelHeight == 0) return
        val density = view.resources.displayMetrics.density.toDouble()
        val space = (if (panelWidth != view.width || panelHeight != view.height) null else cachedSpace)
            ?: calculateSpace(density, panelWidth, panelHeight).also {
                cachedSpace = it
                // Do not recompose the settings/preview window while this window
                // is still preparing its first frame.
                if (entrance == null) reportSpace(it)
            }
        val position = currentPositions[space.orientation]
        val requestedX = (position.x * space.travel.widthDp * density).roundToInt()
        val moved = placedPositions != currentPositions
        val sameOrientation = placedOrientation == space.orientation
        val x = anchoredPanelLeft(anchoredLeft, requestedX,
            (space.travel.widthDp * density).roundToInt(),
            moved || !sameOrientation || reanchor)
        anchoredLeft = x
        placedPositions = currentPositions
        placedOrientation = space.orientation
        val y = (position.y * space.travel.heightDp * density).roundToInt()
        val gravity = Gravity.TOP or Gravity.LEFT
        val width = pendingWidth
        pendingWidth = null
        val jump = Math.hypot((x - params.x).toDouble(), (y - params.y).toDouble()) > GlideThresholdDp * density
        val gliding = glide?.isRunning == true
        when {
            // A preset, Reset or profile switch jumps far in one edit: fly there (ease in, ease out).
            // Joystick edits move a few dp per frame and stay immediate.
            moved && sameOrientation && jump && !gliding && entrance == null && params.gravity == gravity &&
                ValueAnimator.areAnimatorsEnabled() -> {
                startGlide(x, y)
                if (width != null && params.width != width) { params.width = width; updateLayout() }
                return
            }
            // Re-placements during a flight (a new size, or joystick steps) retarget it; restarting
            // it every frame would hold the panel near its start until the steps stop.
            gliding && sameOrientation -> {
                glideToX = x; glideToY = y
                if (width != null && params.width != width) { params.width = width; updateLayout() }
                return
            }
            gliding -> glide?.cancel()
        }
        if (params.x == x && params.y == y && params.gravity == gravity &&
            (width == null || params.width == width)) return
        if (width != null) params.width = width
        params.x = x
        params.y = y
        params.gravity = gravity
        updateLayout()
    }

    private fun startGlide(toX: Int, toY: Int) {
        glide?.cancel()
        val fromX = params.x
        val fromY = params.y
        glideToX = toX; glideToY = toY
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GlideMillis
            // Symmetric ease-in-out: accelerate away, decelerate into place.
            interpolator = PathInterpolator(.65f, 0f, .35f, 1f)
            addUpdateListener {
                if (!attached) return@addUpdateListener
                val f = it.animatedValue as Float
                params.x = (fromX + (glideToX - fromX) * f).roundToInt()
                params.y = (fromY + (glideToY - fromY) * f).roundToInt()
                updateLayout()
            }
            start()
        }
    }

    private fun updateTouchBypass(bypass: Boolean) {
        val flags = if (bypass) params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        // Keep the 0–100% Compose opacity independent. Only bypass mode adds
        // Android's obscuring-opacity multiplier to the entire window.
        val alpha = if (bypass && Build.VERSION.SDK_INT >= 31) {
            windowContext.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        } else 1f
        if (params.flags == flags && params.alpha == alpha) return
        params.flags = flags
        params.alpha = alpha
        if (attached) updateLayout()
    }

    private fun updateLayout() {
        try {
            manager.updateViewLayout(host, params)
        } catch (_: SecurityException) {
            onUpdateFailed()
        } catch (_: WindowManager.BadTokenException) {
            onUpdateFailed()
        } catch (_: IllegalArgumentException) {
            onUpdateFailed()
        }
    }

    /** Explicit width breaks WRAP_CONTENT's feedback loop with the previous left offset. */
    private fun resizeWindow(width: Int) {
        if (!attached || width <= 0 || (params.width == width && pendingWidth == null) || pendingWidth == width) return
        // Never synchronously relayout a platform window from a Compose SideEffect.
        pendingWidth = width
        schedulePlacement()
    }

    fun close() {
        host.removeCallbacks(entranceStart)
        motion?.cancel()
        motion = null
        glide?.cancel()
        glide = null
        entrance?.let { if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnPreDrawListener(it) }
        entrance = null
        exitCompletion?.let(view::removeCallbacks)
        exitCompletion = null
        view.clearAnimation()
        scope.cancel()
        view.removeCallbacks(place)
        if (listening) displays.unregisterDisplayListener(displayListener)
        listening = false
        reportSpace(null)
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        view.disposeComposition()
        if (attached) {
            attached = false
            try {
                manager.removeViewImmediate(host)
            } catch (_: IllegalArgumentException) {
                timber.log.Timber.w("Panel host was already removed")
            }
        }
    }
}

private class WindowOwner : SavedStateRegistryOwner, LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry

    init {
        controller.performAttach()
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.CREATED
    }
}

/** Jumps longer than this (dp) glide; a joystick frame moves at most 12 dp (240 dp/s × 50 ms cap). Phones whose panel is nearly screen-wide have well under 48 dp of horizontal travel. */
private const val GlideThresholdDp = 14.0
private const val GlideMillis = 200L
