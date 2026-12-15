package ds.cooltool.metrics

fun decodeBatteryCurrent(microamps: Int?, at: Long): MetricSample =
    if (microamps == null || microamps == Int.MIN_VALUE) MetricSample.unavailable("Instantaneous battery current is unsupported", Brief.Unsupported)
    else MetricSample.number(microamps / 1000.0, at)

fun decodeFrequency(kilohertz: Long?, at: Long): MetricSample =
    if (kilohertz == null || kilohertz <= 0) MetricSample.unavailable("Selected policy is offline or reports an invalid frequency", Brief.Offline)
    else MetricSample.number(kilohertz / 1000.0, at)

fun decodeWifiSignal(connectedRadios: Int, rssi: Int?, at: Long): MetricSample = when {
    connectedRadios == 0 -> MetricSample.unavailable("No connected Wi-Fi radio", Brief.NoNetwork)
    connectedRadios != 1 -> MetricSample.unavailable("Multiple Wi-Fi radios are ambiguous", Brief.Unsupported)
    rssi == null || rssi !in -126..-1 -> MetricSample.unavailable("Wi-Fi RSSI redacted or unavailable", Brief.NotReported)
    else -> MetricSample.number(rssi.toDouble(), at)
}

fun decodeCellSignal(simReady: Boolean, level: Int?, at: Long): MetricSample = when {
    !simReady -> MetricSample.unavailable("No ready SIM on default subscription", Brief.NoSim)
    level == null || level !in 0..4 -> MetricSample.unavailable("Mobile signal unavailable", Brief.NoSignal)
    else -> MetricSample.number(level.toDouble(), at)
}

fun decodeAmbientTemperature(celsius: Double?, reliable: Boolean, at: Long): MetricSample = when {
    !reliable -> MetricSample.unavailable("Ambient sensor reports unreliable accuracy", Brief.Unreliable)
    celsius == null || !celsius.isFinite() -> MetricSample.unavailable("Invalid ambient sample", Brief.BadData)
    else -> MetricSample.number(celsius, at)
}

fun decodeStorage(availableBytes: Long, totalBytes: Long, at: Long): Map<PanelMetric, MetricSample> =
    if (totalBytes <= 0 || availableBytes !in 0..totalBytes) {
        setOf(PanelMetric.StorageAvailable, PanelMetric.StorageTotal).associateWith { MetricSample.unavailable("Invalid volume capacity", Brief.BadData) }
    } else mapOf(
        PanelMetric.StorageAvailable to MetricSample.number(availableBytes / 1_048_576.0, at),
        PanelMetric.StorageTotal to MetricSample.number(totalBytes / 1_048_576.0, at),
    )
