package ds.cooltool.shelllink

import ds.cooltool.metrics.ShellCommand
import ds.cooltool.metrics.ShellRequest
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * The Shell Link helper. Started by CoolTool through ADB as
 * `app_process /system/bin ds.cooltool.shelllink.ShellLinkHelper`, so it runs with the `shell` UID.
 * It answers only the fixed [ShellRequest]s and runs of the listed [ds.cooltool.metrics.ShellProgram]s
 * (custom Process sources), only on loopback, only after the start token, and exits when its APK
 * disappears (update or uninstall) or on Stop. Arguments go straight to the program, never to a shell.
 */
object ShellLinkHelper {
    private lateinit var statusBar: StatusBarTrick
    private lateinit var ownerLock: java.nio.channels.FileLock

    @JvmStatic
    fun main(args: Array<String>) {
        val token = System.getenv("COOLTOOL_TOKEN")?.takeIf { it.length >= 32 } ?: exitProcess(2)
        val port = System.getenv("COOLTOOL_PORT")?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: exitProcess(2)
        val apk = System.getenv("COOLTOOL_APK")?.let(::File) ?: exitProcess(2)
        val stateDirectory = System.getenv("COOLTOOL_STATE_DIR")?.let(::File) ?: exitProcess(2)
        if (!stateDirectory.exists() && !stateDirectory.mkdir()) exitProcess(3)
        stateDirectory.setReadable(false, false)
        stateDirectory.setWritable(false, false)
        stateDirectory.setExecutable(false, false)
        stateDirectory.setReadable(true, true)
        stateDirectory.setWritable(true, true)
        stateDirectory.setExecutable(true, true)
        // An update can overlap the previous helper's APK watcher. Only one helper owns the journal.
        val ownerChannel = File(stateDirectory, "owner.lock").outputStream().channel
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6)
        while (true) {
            val lock = ownerChannel.tryLock()
            if (lock != null) { ownerLock = lock; break }
            if (System.nanoTime() >= deadline) exitProcess(3)
            Thread.sleep(100)
        }
        statusBar = StatusBarTrick(File(stateDirectory, "statusbar.properties")) { command ->
            String(runChecked(*command.toTypedArray()), Charsets.UTF_8)
        }
        // A prior helper may have been killed between applying and restoring system settings.
        try { statusBar.restore() } catch (_: IOException) { /* Retry through the control request; sensors stay usable. */ }
        Runtime.getRuntime().addShutdownHook(Thread({
            try { statusBar.restore() } catch (_: IOException) { /* The journal remains for the next helper. */ }
        }, "statusbar-restore"))
        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 8)
            }
        } catch (_: IOException) {
            exitProcess(3)
        }
        Thread({
            while (true) {
                Thread.sleep(5_000)
                if (!apk.exists()) {
                    try { statusBar.restore(); exitProcess(0) } catch (_: IOException) { /* Retry restoration. */ }
                }
            }
        }, "apk-watch").apply { isDaemon = true }.start()
        while (true) {
            val socket = try { server.accept() } catch (_: IOException) { continue }
            Thread({ serve(socket, token) }, "client").apply { isDaemon = true }.start()
        }
    }

    private fun serve(socket: Socket, token: String) = socket.use {
        try {
            socket.soTimeout = 10_000
            // Replies are small and the client waits for each one; Nagle plus delayed ACK would add ~40 ms to every round trip.
            socket.tcpNoDelay = true
            val input = socket.getInputStream().buffered()
            val output = socket.getOutputStream()
            val offered = ShellLinkWire.readLine(input) ?: return
            if (!ShellLinkWire.sameToken(offered, token)) return
            socket.soTimeout = 0
            while (true) {
                val line = ShellLinkWire.readLine(input) ?: return
                if (line == ShellLinkWire.HideStatusBar || line == ShellLinkWire.RestoreStatusBar) {
                    respond(output) {
                        statusBar.setHidden(line == ShellLinkWire.HideStatusBar)
                        ByteArray(0)
                    }
                    continue
                }
                if (line.startsWith(ShellLinkWire.RunPrefix)) {
                    val command = ShellCommand.parse(line.removePrefix(ShellLinkWire.RunPrefix))
                    if (command == null) ShellLinkWire.writeError(output, "Program not allowed")
                    else respond(output) { run(command.program.command, *command.arguments.toTypedArray()) }
                    continue
                }
                when (ShellRequest.fromWire(line)) {
                    ShellRequest.Ping -> ShellLinkWire.writeOk(output,
                        "shell-link ${ShellLinkWire.Version} uid=${android.os.Process.myUid()}".toByteArray())
                    ShellRequest.ProcStat -> respond(output) { readFile("/proc/stat") }
                    ShellRequest.DiskStats -> respond(output) { readFile("/proc/diskstats") }
                    ShellRequest.VmStat -> respond(output) { readFile("/proc/vmstat") }
                    ShellRequest.Thermal -> respond(output) { run("dumpsys", "thermalservice") }
                    ShellRequest.Stop -> {
                        try { statusBar.restore() } catch (_: IOException) {
                            ShellLinkWire.writeError(output, "Could not restore status bar; retry Stop")
                            continue
                        }
                        ShellLinkWire.writeOk(output, ByteArray(0))
                        exitProcess(0)
                    }
                    null -> ShellLinkWire.writeError(output, "Unknown request")
                }
            }
        } catch (_: IOException) {
            // The client went away; it reconnects with its token.
        }
    }

    private fun respond(output: java.io.OutputStream, read: () -> ByteArray) {
        val payload = try { read() } catch (error: IOException) {
            ShellLinkWire.writeError(output, error.message ?: "Read failed")
            return
        }
        ShellLinkWire.writeOk(output, payload)
    }

    private fun readFile(path: String): ByteArray = File(path).inputStream().use { bounded(it) }

    internal fun run(vararg command: String): ByteArray = execute(command, checkExit = false)

    internal fun runChecked(vararg command: String): ByteArray = execute(command, checkExit = true)

    private fun execute(command: Array<out String>, checkExit: Boolean): ByteArray {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val expired = AtomicBoolean(false)
        // Reading until EOF would wait forever for a program that never exits; this ends it at the total limit.
        Thread({
            if (!process.waitFor(if (checkExit) 2_000L else ShellLinkWire.RunTimeoutMillis, TimeUnit.MILLISECONDS)) {
                expired.set(true)
                process.destroyForcibly()
            }
        }, "run-limit").apply { isDaemon = true }.start()
        try {
            process.outputStream.close()
            val output = bounded(process.inputStream)
            if (expired.get()) throw IOException(ShellLinkWire.TimedOut)
            // Cut output is not a reading; the program may also be blocked writing the rest.
            if (output.size >= ShellLinkWire.MaxPayload) throw IOException("${command.first()} printed more than 512 KiB")
            // The output ended; a timed waitFor polls in ~100 ms steps. The run-limit thread still ends a hung program.
            process.waitFor()
            if (expired.get()) throw IOException(ShellLinkWire.TimedOut)
            if (checkExit && process.exitValue() != 0) throw IOException("Android rejected status bar operation")
            return output
        } finally {
            process.destroy()
        }
    }

    /** Reads up to the wire limit; longer sources are cut rather than buffered without bound. */
    private fun bounded(stream: java.io.InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(8_192)
        while (buffer.size() < ShellLinkWire.MaxPayload) {
            val count = stream.read(chunk, 0, minOf(chunk.size, ShellLinkWire.MaxPayload - buffer.size()))
            if (count < 0) break
            buffer.write(chunk, 0, count)
        }
        return buffer.toByteArray()
    }
}
