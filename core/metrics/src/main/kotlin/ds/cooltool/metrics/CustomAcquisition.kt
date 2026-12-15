package ds.cooltool.metrics

/** Implementations must contain blocking IO, compilation and evaluation off the app process. */
fun interface CustomAcquisition {
    suspend fun read(sensor: CustomSensor): MetricSample
}

data class CustomDemand(val sensor: CustomSensor, val intervalMillis: Long, val retryRevision: Long = 0)
