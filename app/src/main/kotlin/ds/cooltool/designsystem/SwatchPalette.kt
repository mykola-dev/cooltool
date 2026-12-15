package ds.cooltool.designsystem

import android.content.Context

/** Swatches are values, never profile references. Empty is a valid persisted collection. */
internal object SwatchPalette {
    const val limit = 64

    /** Fourteen hues around the wheel, from sky blue through blue, violet, pink, red, orange,
     * yellow, lemon and green back to teal and turquoise. */
    private val hues = listOf(195f, 212f, 232f, 272f, 315f, 340f, 0f, 28f, 50f, 65f, 82f, 125f, 152f, 175f)

    /** Saturation levels at full brightness: vivid and soft. */
    private val levels = listOf(.85f, .45f)

    /**
     * Default palette: each hue's two saturations side by side (three hues per six-column
     * row), then black, light grey and white, and the semi-transparent panel background
     * and chart colors.
     */
    val seeds: List<Long> = hues.flatMap { h -> levels.map { s -> ds.cooltool.metrics.HsvColor(h, s, 1f).argb() } } +
        listOf(
            0xFF000000L, ds.cooltool.metrics.DefaultSensorArgb, 0xFFFFFFFFL,
            ds.cooltool.metrics.DefaultBackgroundArgb, 0x6658C4F6L,
        )

    /** Appends a new swatch; a full palette stays unchanged. */
    fun append(colors: List<Long>, color: Long): List<Long> =
        if (color !in 0L..0xFFFFFFFFL || colors.size >= limit) colors else colors + color

    fun removeAt(colors: List<Long>, index: Int): List<Long> =
        colors.filterIndexed { position, _ -> position != index }

    fun decode(encoded: String?): List<Long> = if (encoded == null) seeds else
        encoded.split(',').mapNotNull { it.toLongOrNull(16)?.takeIf { color -> color in 0L..0xFFFFFFFFL } }
            .take(limit)

    fun encode(colors: List<Long>): String = colors.joinToString(",") { it.toString(16) }

    const val File = "chooser_swatches"
    private fun preferences(context: Context) = ds.cooltool.preferences.PreferenceFile.of(context, File)

    fun load(context: Context): List<Long> = decode(preferences(context).string("colors"))

    fun save(context: Context, colors: List<Long>) = preferences(context).edit { put("colors", encode(colors)) }
}

/**
 * Chooser palette selection rules, pure for JVM tests. The palette changes only through
 * explicit actions (+, delete, reset); [selected] marks a swatch only while the edited color
 * is the one the user picked from the palette. [ids] are stable per-swatch keys so the grid
 * can animate insertions, removals and moves.
 */
internal data class PaletteSelection(
    val colors: List<Long>, val selected: Int? = null,
    val ids: List<Long> = colors.indices.map(Int::toLong),
) {
    init { require(ids.size == colors.size) }

    private val nextId get() = (ids.maxOrNull() ?: -1L) + 1

    /** The + tile: appends a copy of [color] (no change when the palette is full). */
    fun add(color: Long): PaletteSelection {
        val next = SwatchPalette.append(colors, color)
        return if (next == colors) this else copy(colors = next, ids = ids + nextId)
    }

    fun tap(index: Int): PaletteSelection =
        if (index in colors.indices) copy(selected = index) else this

    /** Any other change of the edited color ends the highlight. */
    fun deselect(): PaletteSelection = if (selected == null) this else copy(selected = null)

    /** Replaces every swatch (fresh keys, so the grid animates the change). */
    fun reset(colors: List<Long>): PaletteSelection {
        val start = nextId
        return PaletteSelection(colors, null, colors.indices.map { start + it })
    }

    /** Removing a swatch never changes the edited color; a removed selection ends the highlight. */
    fun remove(index: Int): PaletteSelection {
        if (index !in colors.indices) return this
        val selected = selected?.let { if (it == index) null else if (it > index) it - 1 else it }
        return PaletteSelection(SwatchPalette.removeAt(colors, index), selected, ids.filterIndexed { i, _ -> i != index })
    }

    val color: Long? get() = selected?.let(colors::getOrNull)
}
