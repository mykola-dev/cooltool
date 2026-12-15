package ds.cooltool.overlay

import android.media.audiofx.Visualizer

/** Native output-mix FFT size used by capture and displayed by settings; null if unavailable. */
fun playbackFftSize(): Int? = runCatching {
    Visualizer.getCaptureSizeRange().lastOrNull()?.takeIf { it >= 2 && it.countOneBits() == 1 }
}.getOrNull()
