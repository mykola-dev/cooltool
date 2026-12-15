package ds.cooltool.cockpit.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable

/** Motion tokens. Every spec collapses to [snap] when the system removes animations. */
@Immutable
class CockpitMotion(val reduced: Boolean) {
    fun <T> tween(durationMillis: Int, easing: Easing = EaseOut, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(durationMillis, delayMillis, easing)

    fun <T> short(easing: Easing = EaseOut): FiniteAnimationSpec<T> = tween(SHORT, easing)
    fun <T> medium(easing: Easing = EaseOut): FiniteAnimationSpec<T> = tween(MEDIUM, easing)
    fun <T> long(easing: Easing = EaseOut): FiniteAnimationSpec<T> = tween(LONG, easing)

    companion object {
        val EaseOut: Easing = CubicBezierEasing(.2f, .8f, .2f, 1f)
        val EaseIn: Easing = CubicBezierEasing(.4f, 0f, 1f, 1f)
        /** Overshooting curve used for thumbs, dots and springs. */
        val EaseSpring: Easing = CubicBezierEasing(.3f, 1.5f, .5f, 1f)
        val EaseStandard: Easing = CubicBezierEasing(.4f, 0f, .2f, 1f)
        const val SHORT = 160
        const val MEDIUM = 240
        const val LONG = 360
    }
}
