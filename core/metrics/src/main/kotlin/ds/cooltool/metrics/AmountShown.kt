package ds.cooltool.metrics

/** Which part of a known total a sensor shows: the free part (as measured) or the used part. */
enum class AmountShown(val key: String) {
    Free("free"), Used("used");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/** RAM, storage and CPU headroom measure a free part of a known total. */
fun hasAmountChoice(metric: PanelMetric) =
    metric == PanelMetric.MemoryAvailable || metric == PanelMetric.StorageAvailable || metric == PanelMetric.CpuHeadroom

fun PanelAppearance.amountShown(metric: PanelMetric): AmountShown = amounts[metric] ?: AmountShown.Free

/**
 * The sample as [amount] asks: Used is total − free, with the measured total (RAM, storage) or
 * 100% (headroom). Without a readable total the value is withheld, never guessed.
 */
fun MetricSample.shownAs(metric: PanelMetric, amount: AmountShown): MetricSample {
    if (amount == AmountShown.Free || !hasAmountChoice(metric)) return this
    val free = (value as? MetricValue.Number)?.value ?: return this
    val total = if (metric == PanelMetric.CpuHeadroom) 100.0 else capacity
    if (total == null || !total.isFinite() || total <= 0 || free !in 0.0..total) {
        return copy(state = SampleState.Waiting, value = null, sampledAtMillis = null, reason = "Waiting for the total")
    }
    return copy(value = MetricValue.Number(total - free))
}
