package ds.cooltool.shelllink

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class ShellLinkWireTest {
    @Test fun okAndErrorResponsesRoundTrip() {
        val out = ByteArrayOutputStream()
        ShellLinkWire.writeOk(out, "cpu 1 2 3\n".toByteArray())
        ShellLinkWire.writeError(out, "denied\nsecond line")
        val input = ByteArrayInputStream(out.toByteArray())
        assertEquals("cpu 1 2 3\n", ShellLinkWire.readResponse(input))
        val error = assertThrows(ShellLinkError::class.java) { ShellLinkWire.readResponse(input) }
        assertEquals("denied second line", error.message)
    }

    @Test fun malformedOrOversizedResponsesAreRejected() {
        assertThrows(java.io.IOException::class.java) {
            ShellLinkWire.readResponse(ByteArrayInputStream("OK 999999\n".toByteArray()))
        }
        assertThrows(java.io.IOException::class.java) {
            ShellLinkWire.readResponse(ByteArrayInputStream("OK 10\nshort".toByteArray()))
        }
        assertThrows(java.io.IOException::class.java) {
            ShellLinkWire.readLine(ByteArrayInputStream(ByteArray(300) { 'a'.code.toByte() }))
        }
    }

    @Test fun tokensCompareExactly() {
        assertTrue(ShellLinkWire.sameToken("abc", "abc"))
        assertFalse(ShellLinkWire.sameToken("abc", "abd"))
        assertFalse(ShellLinkWire.sameToken("abc", "abcd"))
    }
}
