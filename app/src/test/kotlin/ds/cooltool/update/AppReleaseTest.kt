package ds.cooltool.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReleaseTest {
    private fun release(tag: String, digest: String? = "sha256:ABC") = """
        {"tag_name": "$tag", "body": " - Faster\n", "assets": [
          {"name": "cooltool-armeabi-v7a.apk", "browser_download_url": "https://example.org/v7.apk", "size": 10},
          {"name": "cooltool-arm64-v8a.apk", "browser_download_url": "https://example.org/v8.apk", "size": 12
           ${digest?.let { ", \"digest\": \"$it\"" }.orEmpty()}}
        ]}
    """

    @Test
    fun picksTheInstalledAbisApk() {
        val found = AppUpdater.parseRelease(release("v0.2.0"), "0.1.0", "cooltool-arm64-v8a.apk")!!
        assertEquals(AppRelease("0.2.0", "- Faster", "https://example.org/v8.apk", 12, "ABC"), found)
        assertEquals("https://example.org/v7.apk",
            AppUpdater.parseRelease(release("v0.2.0"), "0.1.0", "cooltool-armeabi-v7a.apk")!!.apkUrl)
    }

    @Test
    fun ignoresTheSameOrOlderReleaseAndMissingApks() {
        assertNull(AppUpdater.parseRelease(release("v0.1.0"), "0.1.0", "cooltool-arm64-v8a.apk"))
        assertNull(AppUpdater.parseRelease(release("v0.0.9"), "0.1.0", "cooltool-arm64-v8a.apk"))
        assertNull(AppUpdater.parseRelease(release("v0.2.0"), "0.1.0", "cooltool-x86_64.apk"))
    }

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(AppUpdater.isNewer("0.10.0", "0.9.9"))
        assertTrue(AppUpdater.isNewer("1.0", "0.99.99"))
        assertFalse(AppUpdater.isNewer("0.1.0", "0.1.0-debug"))
        assertFalse(AppUpdater.isNewer("next", "0.1.0"))
    }
}
