package ds.cooltool.metrics

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.Base64

/**
 * A request that failed. The message is one of a few fixed texts, safe to show and log: it never
 * contains the address, which may carry a password.
 */
class HttpFailure(val problem: Problem, val brief: String) : IOException(problem.english)

/** Where a GET goes: [url] has no userinfo, [authorization] is the `Authorization` header taken from it. */
data class HttpTarget(val url: String, val authorization: String?) {
    /** Never prints the address or the credentials. */
    override fun toString() = "HttpTarget"
}

/**
 * The web addresses an Http custom source may read (maintainer decision 2026-12-05, see
 * `docs/custom-sensors.md`): http and https for any host, optionally with `user:password@`
 * credentials that are sent as Basic authentication instead of in the request line. Pure; no IO.
 */
object HttpAddress {
    const val MaxLength = 1024

    /** Responses up to this size are read; a larger one is an error, never a cut reading. */
    const val MaxBytes = 64 * 1024

    /** Why [url] cannot be read, or null when it can. Never quotes the address. */
    fun problem(url: String): Problem? {
        if (url.length > MaxLength) return ProblemKind.UpToCharacters(MaxLength)
        if (url.any { it.isISOControl() }) return ProblemKind.NoControlCharacters()
        val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return ProblemKind.NotWebAddress() }
        return when {
            uri.scheme?.lowercase() !in setOf("http", "https") -> ProblemKind.StartWithHttp()
            uri.host.isNullOrEmpty() -> ProblemKind.EnterHostName()
            else -> null
        }
    }

    fun allowed(url: String) = problem(url) == null

    /** The request for [url], or null when it is not [allowed]. */
    fun target(url: String): HttpTarget? {
        if (!allowed(url)) return null
        val uri = URI(url)
        return HttpTarget(withoutUserinfo(uri), uri.rawUserInfo?.let(::basic))
    }

    /**
     * Where a redirect to [location] leads, or null when that is not a web address. The credentials
     * of [from] go along only to the same host and never from https to http; any in [location] itself are ignored.
     */
    fun redirect(from: HttpTarget, location: String): HttpTarget? {
        val base = URI(from.url)
        val next = try { base.resolve(location.trim()) } catch (_: IllegalArgumentException) { return null }
        val target = target(next.toString()) ?: return null
        val sameHost = URI(target.url).host.equals(base.host, ignoreCase = true)
        val downgrade = base.scheme.equals("https", ignoreCase = true) && !target.url.startsWith("https", ignoreCase = true)
        return HttpTarget(target.url, from.authorization.takeIf { sameHost && !downgrade })
    }

    private fun withoutUserinfo(uri: URI) = buildString {
        append(uri.scheme.lowercase()).append("://").append(uri.rawAuthority.substringAfterLast('@'))
        append(uri.rawPath.orEmpty())
        uri.rawQuery?.let { append('?').append(it) }
    }

    /** `Basic base64(user:password)` from the raw (percent-encoded) userinfo; an absent password is empty. */
    internal fun basic(rawUserInfo: String): String {
        val user = percentDecode(rawUserInfo.substringBefore(':'))
        val password = percentDecode(rawUserInfo.substringAfter(':', ""))
        return "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
    }

    /** Percent escapes as UTF-8 bytes; a malformed escape stays as typed, `+` stays a plus. */
    internal fun percentDecode(text: String): String {
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val high = if (text[i] == '%' && i + 2 < text.length) Character.digit(text[i + 1], 16) else -1
            val low = if (high >= 0) Character.digit(text[i + 2], 16) else -1
            if (low >= 0) { bytes.write(high * 16 + low); i += 3 }
            else {
                val end = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) i + 2 else i + 1
                bytes.write(text.substring(i, end).toByteArray(Charsets.UTF_8)); i = end
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}

/**
 * All of [input] when it has at most [limit] bytes; one more is a [HttpFailure], never a cut reading.
 * [check] runs before each chunk, so a caller can stop a slow or cancelled read.
 */
fun readCapped(input: InputStream, limit: Int = HttpAddress.MaxBytes, check: () -> Unit = {}): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        check()
        val count = input.read(buffer, 0, minOf(buffer.size, limit + 1 - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
        if (output.size() > limit) throw HttpFailure(ProblemKind.ResponseTooLarge(), Brief.TooLarge)
    }
    return output.toByteArray()
}
