package ds.cooltool.metrics

import java.io.ByteArrayInputStream
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class HttpSourceTest {
    private fun basic(user: String, password: String) =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch (_: IllegalArgumentException) { }
    }

    @Test fun onlyHttpAndHttpsAddressesWithAHostAreAllowed() {
        listOf("http://example.com", "https://example.com/a?b=c", "HTTPS://Example.com:8443/x", "http://192.168.1.2:8080/status",
            "http://[::1]/", "https://user:pass@host.example/path", "https://host.example?x=1").forEach {
            assertTrue(it, HttpAddress.allowed(it))
        }
        listOf("", "example.com", "ftp://example.com", "file:///proc/meminfo", "content://x/y", "javascript:alert(1)",
            "http://", "http:///path", "https://", "http:example.com", "http://exa mple.com", "http://host/a b",
            "http://host/\u0007", "https://host/\n", "http://a_b/").forEach {
            assertFalse(it, HttpAddress.allowed(it))
        }
        assertTrue(HttpAddress.allowed("http://h/" + "a".repeat(HttpAddress.MaxLength - 9)))
        assertFalse(HttpAddress.allowed("http://h/" + "a".repeat(HttpAddress.MaxLength - 8)))
    }

    @Test fun problemsNameTheMistakeButNeverQuoteTheAddress() {
        assertNull(HttpAddress.problem("https://example.com")?.english)
        assertEquals("Start with http:// or https://", HttpAddress.problem("ftp://secret:hunter2@example.com")?.english)
        assertEquals("Not a valid web address", HttpAddress.problem("http://secret:hunter2@exa mple.com")?.english)
        assertEquals("Enter a host name", HttpAddress.problem("http://secret:hunter2@/")?.english)
        listOf("ftp://secret:hunter2@example.com", "http://secret:hunter2@exa mple.com", "http://secret:hunter2@/",
            "http://secret:hunter2@h/" + "a".repeat(2000)).forEach {
            assertFalse(HttpAddress.problem(it)!!.english.contains("hunter2"))
        }
    }

    @Test fun bindingsUseTheSameRules() {
        CustomBinding(CustomSourceKind.Http, "https://api.open-meteo.com/v1/forecast?latitude=50.45")
        rejects { CustomBinding(CustomSourceKind.Http, "ftp://example.com") }
        rejects { CustomBinding(CustomSourceKind.Http, "/proc/meminfo") }
        rejects { CustomBinding(CustomSourceKind.Attribute, "https://example.com") }
    }

    @Test fun credentialsBecomeABasicHeaderAndLeaveTheRequestAddress() {
        val target = HttpAddress.target("https://alice:s3cret@Example.com:8443/a/b?x=1&y=2#frag")!!
        assertEquals("https://Example.com:8443/a/b?x=1&y=2", target.url)
        assertEquals(basic("alice", "s3cret"), target.authorization)
        val plain = HttpAddress.target("http://example.com")!!
        assertEquals("http://example.com", plain.url)
        assertNull(plain.authorization)
        assertEquals("http://example.com?q=1", HttpAddress.target("http://u:p@example.com?q=1")!!.url)
        assertNull(HttpAddress.target("ftp://example.com"))
        // A user without a password still sends the colon; an empty user is allowed too.
        assertEquals(basic("alice", ""), HttpAddress.target("http://alice@example.com")!!.authorization)
        assertEquals(basic("", "pw"), HttpAddress.target("http://:pw@example.com")!!.authorization)
    }

    @Test fun credentialsArePercentDecodedAsUtf8() {
        // "p@ss:w/rd#?" must be escaped to sit in the address; the colon splits the user from the password.
        val target = HttpAddress.target("https://us%40er:p%40ss%3Aw%2Frd%23%3F@host.example/x")!!
        assertEquals(basic("us@er", "p@ss:w/rd#?"), target.authorization)
        assertEquals("https://host.example/x", target.url)
        assertEquals(basic("Ж", "пароль"), HttpAddress.target("http://%D0%96:%D0%BF%D0%B0%D1%80%D0%BE%D0%BB%D1%8C@h/")!!.authorization)
        // Unescaped non-ASCII is taken as typed, a plus stays a plus and a lone percent sign stays as it is.
        assertEquals(basic("Жук", "a+b"), HttpAddress.target("http://Жук:a+b@h/")!!.authorization)
        assertEquals("a%zz%", HttpAddress.percentDecode("a%zz%"))
        assertEquals("100%", HttpAddress.percentDecode("100%25"))
        assertEquals("a b", HttpAddress.percentDecode("a%20b"))
        assertEquals("😀", HttpAddress.percentDecode("😀"))
    }

    @Test fun theTargetNeverPrintsTheAddressOrCredentials() {
        val target = HttpAddress.target("https://alice:s3cret@example.com/x")!!
        assertFalse(target.toString().let { it.contains("s3cret") || it.contains("example") || it.contains("alice") })
    }

    @Test fun redirectsKeepCredentialsOnlyForTheSameHostWithoutDowngrade() {
        val from = HttpAddress.target("https://alice:s3cret@example.com/a")!!
        val auth = from.authorization
        assertEquals(HttpTarget("https://example.com/b", auth), HttpAddress.redirect(from, "/b"))
        assertEquals(HttpTarget("https://EXAMPLE.com/c?d=1", auth), HttpAddress.redirect(from, " https://EXAMPLE.com/c?d=1 "))
        assertEquals(HttpTarget("https://example.com/rel", auth), HttpAddress.redirect(from, "rel"))
        // Another host, or plain http, never receives them.
        assertEquals(HttpTarget("https://other.example/", null), HttpAddress.redirect(from, "https://other.example/"))
        assertEquals(HttpTarget("http://example.com/", null), HttpAddress.redirect(from, "http://example.com/"))
        // Credentials written into the Location are ignored, not used.
        assertEquals(HttpTarget("https://other.example/", null), HttpAddress.redirect(from, "https://x:y@other.example/"))
        // http to https on the same host is an upgrade: they stay.
        val plain = HttpAddress.target("http://alice:s3cret@example.com/")!!
        assertEquals(HttpTarget("https://example.com/", plain.authorization), HttpAddress.redirect(plain, "https://example.com/"))
        // Only web addresses can be followed.
        assertNull(HttpAddress.redirect(from, "ftp://example.com/"))
        assertNull(HttpAddress.redirect(from, "file:///proc/meminfo"))
        assertNull(HttpAddress.redirect(from, "http://exa mple.com/"))
    }

    @Test fun readsAreCappedAndNeverCut() {
        val full = ByteArray(HttpAddress.MaxBytes) { 'a'.code.toByte() }
        assertArrayEquals(full, readCapped(ByteArrayInputStream(full)))
        assertEquals(0, readCapped(ByteArrayInputStream(ByteArray(0))).size)
        val failure = try { readCapped(ByteArrayInputStream(full + 'b'.code.toByte())); null } catch (error: HttpFailure) { error }
        assertEquals("Response too large", failure?.message)
        assertEquals(Brief.TooLarge, failure?.brief)
        assertEquals(10, readCapped(ByteArrayInputStream(ByteArray(10)), limit = 10).size)
        assertThrows(HttpFailure::class.java) { readCapped(ByteArrayInputStream(ByteArray(11)), limit = 10) }
        // The limit holds when the source hands out one byte at a time.
        val slow = object : java.io.InputStream() {
            var left = 11
            override fun read() = if (left-- > 0) 1 else -1
        }
        assertThrows(HttpFailure::class.java) { readCapped(slow, limit = 10) }
    }

    @Test fun aCallerCanStopAReadBetweenChunks() {
        var chunks = 0
        val stopped = assertThrows(HttpFailure::class.java) {
            readCapped(ByteArrayInputStream(ByteArray(40_000))) { if (++chunks == 3) throw HttpFailure(ProblemKind.TimedOut(), Brief.Timeout) }
        }
        assertEquals("Timed out", stopped.message)
    }
}
