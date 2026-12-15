package ds.cooltool.sensors

import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.decodeToyboxUptime
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** One ordinary-UID Toybox invocation. No shell, helper service, stdin or user-controlled command. */
internal suspend fun readSystemLoad(at: Long): MetricSample {
    val process = try {
        ProcessBuilder("/system/bin/toybox", "uptime").redirectErrorStream(true).apply {
            environment()["LC_ALL"] = "C"
            environment()["LANG"] = "C"
        }.start()
    } catch (_: IOException) {
        return MetricSample.unavailable("Toybox uptime could not start on this device", Brief.Unsupported)
    }
    try {
        // Wait before reading: bounded output normally fits the pipe. An excessive writer
        // times out rather than blocking a reader or allocating an unbounded document.
        val exited = runInterruptible(Dispatchers.IO) { process.waitFor(1_500, TimeUnit.MILLISECONDS) }
        if (!exited) return MetricSample.unavailable("Toybox uptime exceeded the 1.5 s acquisition limit", Brief.Timeout)
        if (process.exitValue() != 0) return MetricSample.unavailable("Toybox uptime failed for this application", Brief.IoError)
        val bytes = ByteArray(4097)
        var count = 0
        while (count < bytes.size) {
            val read = process.inputStream.read(bytes, count, bytes.size - count)
            if (read < 0) break
            count += read
        }
        if (count > 4096) return MetricSample.unavailable("Toybox uptime output exceeded 4 KiB", Brief.TooLarge)
        return decodeToyboxUptime(String(bytes, 0, count, Charsets.UTF_8), at)
    } finally {
        // Cancellation of a method, inspection or panel lease also reaps the child.
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                process.destroyForcibly()
                process.waitFor()
            } finally {
                process.inputStream.close()
                process.errorStream.close()
                process.outputStream.close()
            }
        }
    }
}
