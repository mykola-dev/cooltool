package ds.cooltool.cockpit.icon

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser

/** Uniform scale and offset that place a glyph's drawn bounds in a square box. */
data class IconFit(val scale: Float, val dx: Float, val dy: Float)

/**
 * Centres [bounds] (24-grid units) in a [box] px square. With [fill] the larger side spans
 * the box minus [inset] (half the stroke on each side), removing the grid's internal padding;
 * otherwise the grid scale is kept and only the centre moves. A zero-size side (a line)
 * still centres. Pure, for JVM tests.
 */
fun iconFit(bounds: Rect, box: Float, inset: Float, fill: Boolean): IconFit {
    val extent = maxOf(bounds.width, bounds.height)
    val scale = if (fill && extent > 0f) (box - inset).coerceAtLeast(0f) / extent else box / 24f
    return IconFit(scale, box / 2 - bounds.center.x * scale, box / 2 - bounds.center.y * scale)
}

private val parsedPaths = HashMap<CockpitIcon, Path>()
private val parsedBounds = HashMap<CockpitIcon, Rect>()

internal fun basePath(icon: CockpitIcon): Path =
    parsedPaths.getOrPut(icon) { PathParser().parsePathString(icon.path).toPath() }

/** Drawn bounds of the raw glyph in 24-grid units (stroke excluded). */
fun CockpitIcon.gridBounds(): Rect = parsedBounds.getOrPut(this) { basePath(this).getBounds() }

/**
 * The glyph as a path in a [box] px square, optically centred (see [iconFit]).
 * [inset] is the stroke width in px for stroked glyphs.
 */
fun CockpitIcon.fittedPath(box: Float, inset: Float, fill: Boolean): Path = fitted(basePath(this), box, inset, fill)

/** The glyph's [CockpitIcon.solid] parts placed exactly like [fittedPath], or null. */
fun CockpitIcon.fittedSolidPath(box: Float, inset: Float, fill: Boolean): Path? =
    solid?.let { fitted(solidPaths.getOrPut(this) { PathParser().parsePathString(it).toPath() }, box, inset, fill) }

private val solidPaths = HashMap<CockpitIcon, Path>()

private fun CockpitIcon.fitted(source: Path, box: Float, inset: Float, fill: Boolean): Path {
    val fit = iconFit(gridBounds(), box, if (filled) 0f else inset, fill)
    return Path().apply {
        addPath(source)
        transform(Matrix().apply {
            translate(fit.dx, fit.dy)
            scale(fit.scale, fit.scale)
        })
    }
}
