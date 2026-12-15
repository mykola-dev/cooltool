package ds.cooltool.metrics

/** Explicit user-selected acquisition; never an automatic fallback chain. */
interface MeasurementMethod {
    val id: String
    val title: String
    val scope: String
}
