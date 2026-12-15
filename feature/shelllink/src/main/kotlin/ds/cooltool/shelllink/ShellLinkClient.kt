package ds.cooltool.shelllink

import ds.cooltool.metrics.ShellRequest
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** One authenticated loopback connection to the helper; callers serialize access. */
internal class ShellLinkClient(private val port: Int, private val token: String) {
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    /** Retries once on a fresh connection, so a helper restart or idle drop is transparent. */
    fun request(request: ShellRequest, timeoutMillis: Int = ShellLinkWire.ClientTimeoutMillis): String = request(request.wire, timeoutMillis)

    fun request(line: String, timeoutMillis: Int = ShellLinkWire.ClientTimeoutMillis): String = try {
        attempt(line, timeoutMillis)
    } catch (error: ShellLinkError) {
        throw error
    } catch (error: java.net.SocketTimeoutException) {
        // A slow answer is not a dropped connection: no second attempt, so one read never takes twice as long.
        close()
        throw error
    } catch (_: IOException) {
        close()
        attempt(line, timeoutMillis)
    }

    private fun attempt(line: String, timeoutMillis: Int): String {
        if (socket == null) {
            val fresh = Socket()
            try {
                fresh.connect(InetSocketAddress(ShellLinkAdb.Loopback, port), 1_000)
                fresh.tcpNoDelay = true
                input = fresh.getInputStream().buffered()
                output = fresh.getOutputStream()
                ShellLinkWire.writeLine(output!!, token)
            } catch (error: IOException) {
                fresh.close()
                throw error
            }
            socket = fresh
        }
        socket!!.soTimeout = timeoutMillis
        ShellLinkWire.writeLine(output!!, line)
        return ShellLinkWire.readResponse(input!!)
    }

    fun close() {
        try { socket?.close() } catch (_: IOException) { }
        socket = null
        input = null
        output = null
    }
}
