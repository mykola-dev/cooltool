package ds.cooltool.custom

import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.ProblemKind
import ds.cooltool.metrics.problem
import ds.cooltool.metrics.CustomSourceKind
import ds.cooltool.metrics.HttpAddress
import ds.cooltool.metrics.HttpFailure
import ds.cooltool.metrics.HttpTarget
import ds.cooltool.metrics.readCapped
import ds.cooltool.metrics.timeoutMillis
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * One plain GET (`docs/custom-sensors.md`):
 * a 60 s total, redirects followed up to five times, a 2xx body up to [HttpAddress.MaxBytes]. Requests run in
 * parallel, at most [MaxConcurrent] at once. Credentials in the address go out as a Basic header, never in the
 * request line. Every [HttpFailure] carries a fixed text and a brief: neither contains the address, which may hold a password.
 * [online] tells "no network" from "host not found" when the name cannot be resolved.
 */
internal class HttpSource(private val userAgent: String, private val online: () -> Boolean = { true }) {
    private val permits = Semaphore(MaxConcurrent)

    suspend fun get(url: String): ByteArray = permits.withPermit {
        request(HttpAddress.target(url) ?: throw HttpFailure(ProblemKind.NotWebAddress(), Brief.Invalid), HttpAddress.MaxBytes)
    }

    /** A GET with its own `Authorization` header (a Home Assistant token) and size cap. */
    suspend fun get(target: HttpTarget, maxBytes: Int): ByteArray = permits.withPermit { request(target, maxBytes) }

    private suspend fun request(first: HttpTarget, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        var target = first
        val job = coroutineContext[Job]
        val deadline = System.nanoTime() + TotalMillis * 1_000_000
        fun remaining() = ((deadline - System.nanoTime()) / 1_000_000).also {
            if (it <= 0) throw HttpFailure(ProblemKind.TimedOut(), Brief.Timeout)
        }
        for (hop in 0..MaxRedirects) {
            val connection = try { URL(target.url).openConnection() as HttpURLConnection } catch (_: IOException) {
                throw HttpFailure(ProblemKind.NotWebAddress(), Brief.Invalid)
            }
            try {
                connection.connectTimeout = minOf(ConnectMillis, remaining()).toInt()
                connection.readTimeout = minOf(ReadMillis, remaining()).toInt()
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", userAgent)
                target.authorization?.let { connection.setRequestProperty("Authorization", it) }
                val status = connection.responseCode
                when (status) {
                    in 200..299 -> return@withContext connection.inputStream.use { body ->
                        readCapped(body, maxBytes) { job?.ensureActive(); remaining() }
                    }
                    301, 302, 303, 307, 308 -> {
                        val next: HttpTarget? = connection.getHeaderField("Location")?.let { HttpAddress.redirect(target, it) }
                        target = next ?: throw HttpFailure(ProblemKind.HttpStatus(status), Brief.http(status))
                    }
                    else -> throw HttpFailure(ProblemKind.HttpStatus(status), Brief.http(status))
                }
            } catch (error: HttpFailure) { throw error }
            catch (error: CancellationException) { throw error }
            catch (error: IOException) { throw describe(error, online()) }
            finally { connection.disconnect() }
        }
        throw HttpFailure(ProblemKind.TooManyRedirects(), Brief.RedirectLoop)
    }

    companion object {
        /** The whole request: the same figure every other layer of a read of this kind agrees with. */
        val TotalMillis = CustomSourceKind.Http.timeoutMillis
        const val ConnectMillis = 15_000L
        const val ReadMillis = 30_000L
        const val MaxRedirects = 5
        /** Safety cap on parallel requests across all sensors. */
        const val MaxConcurrent = 8

        /** A fixed text and brief per kind of failure: exception messages often quote the host name. */
        fun describe(error: IOException, online: Boolean): HttpFailure = when {
            // Without a connection every network error is the same cause.
            !online && (error is UnknownHostException || error is ConnectException ||
                error is NoRouteToHostException || error is SocketTimeoutException) ->
                HttpFailure(ProblemKind.NoNetworkConnection(), Brief.NoNetwork)
            error is UnknownHostException -> HttpFailure(ProblemKind.HostNotFound(), Brief.HostNotFound)
            error is SocketTimeoutException -> HttpFailure(ProblemKind.TimedOut(), Brief.Timeout)
            error is ConnectException || error is NoRouteToHostException -> HttpFailure(ProblemKind.ConnectionFailed(), Brief.CantConnect)
            error is SSLException -> HttpFailure(ProblemKind.SecureConnectionFailed(), Brief.SecureFailed)
            else -> HttpFailure(ProblemKind.NetworkError(), Brief.IoError)
        }
    }
}
