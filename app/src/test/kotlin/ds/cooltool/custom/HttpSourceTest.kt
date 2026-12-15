package ds.cooltool.custom

import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.HttpFailure
import java.io.IOException
import java.net.ConnectException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class HttpSourceTest {
    private val server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    private val url get() = "http://127.0.0.1:${server.localPort}/value"
    private val release = CountDownLatch(1)
    private val open = AtomicInteger()
    private val peak = AtomicInteger()
    private val answers = AtomicInteger()
    @Volatile private var status = 200
    private val sockets = mutableListOf<Socket>()

    private fun serve(wait: Boolean) = Thread {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: IOException) { return@Thread }
            synchronized(sockets) { sockets += socket }
            Thread {
                try {
                    val now = open.incrementAndGet()
                    peak.updateAndGet { maxOf(it, now) }
                    socket.getInputStream().bufferedReader().readLine()
                    if (wait) release.await(20, TimeUnit.SECONDS)
                    val body = "21.5"
                    socket.getOutputStream().write(("HTTP/1.1 $status X\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body")
                        .toByteArray())
                    socket.getOutputStream().flush()
                    answers.incrementAndGet()
                } catch (_: IOException) {
                } finally { open.decrementAndGet(); socket.close() }
            }.apply { isDaemon = true }.start()
        }
    }.apply { isDaemon = true }.start()

    @After fun stop() {
        release.countDown()
        server.close()
        synchronized(sockets) { sockets.forEach { runCatching { it.close() } } }
    }

    @Test fun aSuccessfulGetReturnsTheBody() {
        serve(wait = false)
        val body = runBlocking { HttpSource("CoolTool/test").get(url) }
        assertEquals("21.5", String(body))
    }

    @Test fun aNon2xxStatusIsABriefHttpError() {
        serve(wait = false)
        status = 404
        val failure = assertThrows(HttpFailure::class.java) { runBlocking { HttpSource("CoolTool/test").get(url) } }
        assertEquals("HTTP 404", failure.message)
        assertEquals("HTTP 404", failure.brief)
        status = 503
        assertEquals("HTTP 503", assertThrows(HttpFailure::class.java) { runBlocking { HttpSource("t").get(url) } }.brief)
    }

    @Test fun aClosedPortIsCantConnectAndNoNetworkWhenOffline() {
        val port = server.localPort
        server.close()
        val address = "http://127.0.0.1:$port/"
        assertEquals(Brief.CantConnect, assertThrows(HttpFailure::class.java) { runBlocking { HttpSource("t").get(address) } }.brief)
        val offline = assertThrows(HttpFailure::class.java) { runBlocking { HttpSource("t", online = { false }).get(address) } }
        assertEquals(Brief.NoNetwork, offline.brief)
        // No address, host name or password in what is shown.
        assertFalse(offline.message!!.contains("127.0.0.1"))
    }

    @Test fun anInvalidAddressIsRejectedBeforeAnyRequest() {
        val failure = assertThrows(HttpFailure::class.java) { runBlocking { HttpSource("t").get("ftp://example.com/") } }
        assertEquals(Brief.Invalid, failure.brief)
    }

    @Test fun networkExceptionsMapToTheirOwnBriefs() {
        assertEquals(Brief.HostNotFound, HttpSource.describe(UnknownHostException("secret.example"), online = true).brief)
        assertEquals(Brief.NoNetwork, HttpSource.describe(UnknownHostException("secret.example"), online = false).brief)
        assertEquals(Brief.Timeout, HttpSource.describe(SocketTimeoutException("Read timed out"), online = true).brief)
        assertEquals(Brief.NoNetwork, HttpSource.describe(SocketTimeoutException(), online = false).brief)
        assertEquals(Brief.CantConnect, HttpSource.describe(ConnectException("Connection refused"), online = true).brief)
        assertEquals(Brief.SecureFailed, HttpSource.describe(SSLHandshakeException("bad cert for secret.example"), online = true).brief)
        assertEquals(Brief.IoError, HttpSource.describe(IOException("boom secret.example"), online = true).brief)
        listOf(UnknownHostException("secret.example"), SSLHandshakeException("secret.example"), IOException("secret.example"))
            .forEach { assertFalse(HttpSource.describe(it, true).message!!.contains("secret")) }
    }

    @Test fun requestsRunInParallelUpToTheSafetyCap() {
        serve(wait = true)
        val source = HttpSource("t")
        runBlocking {
            val requests = (1..12).map { async(Dispatchers.IO) { String(source.get(url)) } }
            val deadline = System.nanoTime() + 10_000_000_000L
            while (open.get() < HttpSource.MaxConcurrent && System.nanoTime() < deadline) Thread.sleep(20)
            // Give a ninth request the chance to (wrongly) connect.
            Thread.sleep(300)
            assertEquals(8, HttpSource.MaxConcurrent)
            assertEquals(HttpSource.MaxConcurrent, peak.get())
            release.countDown()
            assertEquals(List(12) { "21.5" }, requests.awaitAll())
        }
        assertEquals(HttpSource.MaxConcurrent, peak.get())
    }
}
