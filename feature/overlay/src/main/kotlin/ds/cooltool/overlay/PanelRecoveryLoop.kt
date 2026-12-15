package ds.cooltool.overlay

/**
 * Rechecks screen/keyguard transitions after their broadcast, which can precede
 * the actual state change. While interactive, also repairs a lost window without
 * requiring an Activity resume. The scheduler must not wake a sleeping device.
 */
internal class PanelRecoveryLoop(
    private val post: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val isInteractive: () -> Boolean,
    private val reconcile: () -> Unit,
) {
    private var running = false
    private val tick = Runnable {
        if (running) {
            reconcile()
            if (running && isInteractive()) schedule()
        }
    }

    fun start() {
        running = true
        signal()
    }

    fun signal() {
        if (!running) return
        cancel(tick)
        reconcile()
        // One delayed check even if SCREEN_ON arrived before isInteractive changed.
        if (running) schedule()
    }

    fun stop() {
        running = false
        cancel(tick)
    }

    private fun schedule() {
        cancel(tick)
        post(tick, 2_000L)
    }
}
