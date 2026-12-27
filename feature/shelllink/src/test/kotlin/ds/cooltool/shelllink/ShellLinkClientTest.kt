package ds.cooltool.shelllink

import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertThrows
import org.junit.Test

/** Stop and Forget tell a helper that is gone from one that failed by the exception type. */
class ShellLinkClientTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    @Test fun missingHelperIsConnectionRefused() {
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        assertThrows(ConnectException::class.java) { ShellLinkClient(port, "token").request("stop", 1_000) }
    }

    @Test fun helperThatReportsAnErrorIsNotGone() {
        ServerSocket(0, 1, loopback).use { server ->
            thread(isDaemon = true) {
                server.accept().use {
                    val input = it.getInputStream().buffered()
                    ShellLinkWire.readLine(input)
                    ShellLinkWire.readLine(input)
                    ShellLinkWire.writeError(it.getOutputStream(), "Could not restore")
                }
            }
            assertThrows(ShellLinkError::class.java) { ShellLinkClient(server.localPort, "token").request("stop", 2_000) }
        }
    }
}
