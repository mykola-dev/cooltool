package ds.cooltool.metrics

/** Android CURRENT_NOW only; never substitute a file or another battery property. */
fun currentNowSample(microamps: Long?, at: Long): MetricSample {
    if (microamps == null || microamps == Long.MIN_VALUE || microamps == Long.MAX_VALUE ||
        microamps == Int.MIN_VALUE.toLong()) {
        return MetricSample.unavailable("Android CURRENT_NOW unsupported or unreadable", Brief.Unsupported)
    }
    return MetricSample.number(microamps / 1000.0, at).copy(
        reason = "Source: Android CURRENT_NOW. Instantaneous net battery current; µA → mA. " +
            "Contract: positive charging, negative discharging. OEM units/sign are not independently calibrated.",
    )
}
