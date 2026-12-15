package ds.cooltool

/** Stored widths are panel content dp; editor-only padding must never be persisted. */
internal class ColumnEditorScale(
    editorFontPixels: Float,
    panelFontPixels: Float,
    private val horizontalPaddingDp: Float,
) {
    init {
        require(editorFontPixels.isFinite() && editorFontPixels > 0)
        require(panelFontPixels.isFinite() && panelFontPixels > 0)
        require(horizontalPaddingDp.isFinite() && horizontalPaddingDp >= 0)
    }

    val ratio = editorFontPixels / panelFontPixels
    fun editorWidth(panelWidthDp: Float): Float = panelWidthDp * ratio + horizontalPaddingDp
    fun panelWidth(editorWidthDp: Float): Float =
        ((editorWidthDp - horizontalPaddingDp) / ratio).coerceIn(MinPanelWidth, MaxPanelWidth)
    val editorRange get() = editorWidth(MinPanelWidth)..editorWidth(MaxPanelWidth)
    val resizeStepDp get() = 8f * ratio

    private companion object {
        val MinPanelWidth = ds.cooltool.metrics.LabelColumnWidthRange.first.toFloat()
        val MaxPanelWidth = ds.cooltool.metrics.LabelColumnWidthRange.last.toFloat()
    }
}
