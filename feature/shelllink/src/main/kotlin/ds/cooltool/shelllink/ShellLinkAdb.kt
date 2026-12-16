package ds.cooltool.shelllink

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * CoolTool's ADB client identity: an RSA key pair and self-signed certificate in app-private
 * storage. Pairing, or Allow debugging on port 5555, authorizes this key with the device's own
 * adbd; Forget pairing deletes it. [timeoutSeconds] bounds connecting, including the wait for the
 * user's answer to Allow debugging.
 */
internal class ShellLinkAdb private constructor(
    private val key: PrivateKey,
    private val certificate: Certificate,
    timeoutSeconds: Long,
) : AbsAdbConnectionManager() {
    init {
        setApi(Build.VERSION.SDK_INT)
        setHostAddress(Loopback)
        setTimeout(timeoutSeconds, TimeUnit.SECONDS)
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = certificate
    override fun getDeviceName() = "CoolTool"

    /** Runs one fixed shell command over ADB and returns its output (bounded). */
    fun shell(command: String): String {
        val stream = openStream("shell:$command")
        return stream.use {
            val input = it.openInputStream()
            val output = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(4_096)
            while (output.size() < ShellLinkWire.MaxPayload) {
                val count = try { input.read(chunk) } catch (_: IOException) { -1 }
                if (count < 0) break
                output.write(chunk, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    companion object {
        const val Loopback = "127.0.0.1"
        /** Where adbd listens after `adb tcpip 5555` or a TV's Network debugging. */
        const val TcpPort = 5555

        private fun directory(context: Context) = File(context.noBackupFilesDir, "shell_link")

        fun hasIdentity(context: Context) = File(directory(context), "adb.key").exists()

        fun forget(context: Context) {
            directory(context).deleteRecursively()
        }

        fun load(context: Context, timeoutSeconds: Long = 10): ShellLinkAdb {
            val dir = directory(context).apply { mkdirs() }
            val keyFile = File(dir, "adb.key")
            val certFile = File(dir, "adb.crt")
            if (keyFile.exists() && certFile.exists()) {
                try {
                    val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                    val cert = certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
                    return ShellLinkAdb(key, cert, timeoutSeconds)
                } catch (_: Exception) {
                    // Corrupt identity: replace it; the user pairs again.
                }
            }
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
            val name = X500Name("CN=CoolTool")
            val now = System.currentTimeMillis()
            val holder = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(now), Date(now - 86_400_000L),
                Date(now + 30L * 365 * 86_400_000L), name, pair.public)
                .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
            val cert = JcaX509CertificateConverter().getCertificate(holder)
            val keyTemp = File(dir, "adb.key.tmp").apply { writeBytes(pair.private.encoded) }
            val certTemp = File(dir, "adb.crt.tmp").apply { writeBytes(cert.encoded) }
            if (!keyTemp.renameTo(keyFile) || !certTemp.renameTo(certFile)) throw IOException("Could not store the Shell Link key")
            return ShellLinkAdb(pair.private, cert, timeoutSeconds)
        }
    }
}
