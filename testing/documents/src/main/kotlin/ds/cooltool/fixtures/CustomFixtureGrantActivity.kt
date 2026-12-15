package ds.cooltool.fixtures

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract

/** Test APK owner grants only its synthetic fixture documents to the ordinary target UID. */
class CustomFixtureGrantActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listOf("ok", "oversize", "badutf8", "pipe", "virtual", "denied", "hangopen", "hangquery").forEach {
            val uri = DocumentsContract.buildDocumentUri("ds.cooltool.custom.fixtures", it)
            if (intent.getBooleanExtra("revoke", false)) revokeUriPermission("ds.cooltool.debug", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            else grantUriPermission("ds.cooltool.debug", uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        sendBroadcast(Intent("ds.cooltool.custom.FIXTURES_READY").setPackage("ds.cooltool.debug"))
        finish()
    }
}
