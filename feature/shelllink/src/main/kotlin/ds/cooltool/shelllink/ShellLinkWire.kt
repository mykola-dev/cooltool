package ds.cooltool.shelllink

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Loopback wire format between the app and the helper. The client sends its token line once, then
 * one request per line (a fixed request or `run <program> <arguments>`); every request gets `OK <length>\n<bytes>` or `ERR <message>\n`.
 */
internal object ShellLinkWire {
    const val Version = 3
    const val HideStatusBar = "statusbar-hide"
    const val RestoreStatusBar = "statusbar-restore"
    const val ControlTimeoutMillis = 60_000
    /** Our own bound on one reply (not a system limit): room for `dumpsys display` (~170 KB). */
    const val MaxPayload = 524_288
    /** Fits `run ` and a [ds.cooltool.metrics.ShellCommand] of up to 512 characters. */
    const val MaxLine = 1_024
    /** Prefix of a program run request: `run <program> <arguments>`. */
    const val RunPrefix = "run "
    /** A program or file read may take this long in the helper (`docs/custom-sensors.md`: Process total 10 s). */
    const val RunTimeoutMillis = 10_000L
    /** The client waits a second longer than the helper (and less than the engine's 12 s), so the helper reports its own timeout. */
    const val ClientTimeoutMillis = 11_000
    /** The exact ERR text of a helper-side timeout; the client matches it, never free text. */
    const val TimedOut = "timed out"

    fun readLine(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) return if (bytes.size() == 0) null else throw IOException("Truncated line")
            if (next == '\n'.code) return bytes.toString(Charsets.UTF_8.name())
            if (bytes.size() >= MaxLine) throw IOException("Line too long")
            bytes.write(next)
        }
    }

    fun writeLine(output: OutputStream, line: String) {
        output.write((line + "\n").toByteArray(Charsets.UTF_8))
        output.flush()
    }

    fun writeOk(output: OutputStream, payload: ByteArray) {
        output.write("OK ${payload.size}\n".toByteArray(Charsets.UTF_8))
        output.write(payload)
        output.flush()
    }

    fun writeError(output: OutputStream, message: String) =
        writeLine(output, "ERR " + message.replace('\n', ' ').take(MaxLine - 8))

    /** The payload of one response; throws [ShellLinkError] for an ERR reply. */
    fun readResponse(input: InputStream): String {
        val header = readLine(input) ?: throw IOException("Helper closed the connection")
        if (header.startsWith("ERR ")) throw ShellLinkError(header.removePrefix("ERR "))
        val length = header.removePrefix("OK ").toIntOrNull()?.takeIf { header.startsWith("OK ") && it in 0..MaxPayload }
            ?: throw IOException("Malformed helper response")
        val payload = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(payload, read, length - read)
            if (count < 0) throw IOException("Truncated helper response")
            read += count
        }
        return String(payload, Charsets.UTF_8)
    }

    /** Constant-time comparison so the token cannot be guessed byte by byte. */
    fun sameToken(a: String, b: String): Boolean {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        var difference = x.size xor y.size
        for (i in 0 until maxOf(x.size, y.size)) difference = difference or (x.getOrElse(i) { 0 }.toInt() xor y.getOrElse(i) { 0 }.toInt())
        return difference == 0
    }
}

internal class ShellLinkError(message: String) : IOException(message) {
    val timedOut get() = message == ShellLinkWire.TimedOut
}
