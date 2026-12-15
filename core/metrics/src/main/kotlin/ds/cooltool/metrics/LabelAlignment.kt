package ds.cooltool.metrics

/** Whole text-block placement, in physical directions independent of locale.
 * These values never align individual labels or change constructor geometry.
 */
enum class LabelHorizontalAlignment { Left, Center, Right }
enum class LabelVerticalAlignment { Top, Center, Bottom }

/** Non-negative free space only: overflow always clips rather than shifting past the leading edge. */
fun labelHorizontalOffset(alignment: LabelHorizontalAlignment, available: Int, content: Int): Int {
    val free = (available - content).coerceAtLeast(0)
    return when (alignment) {
        LabelHorizontalAlignment.Left -> 0
        LabelHorizontalAlignment.Center -> free / 2
        LabelHorizontalAlignment.Right -> free
    }
}

fun labelVerticalOffset(alignment: LabelVerticalAlignment, available: Int, content: Int): Int {
    val free = (available - content).coerceAtLeast(0)
    return when (alignment) {
        LabelVerticalAlignment.Top -> 0
        LabelVerticalAlignment.Center -> free / 2
        LabelVerticalAlignment.Bottom -> free
    }
}
