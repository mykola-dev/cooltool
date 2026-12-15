package ds.cooltool.fixtures

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import java.io.File

/** Test-only deterministic provider, including a provider that ignores cancellation on open. */
class CustomFixtureProvider : DocumentsProvider() {
    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID, DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_FLAGS, DocumentsContract.Root.COLUMN_MIME_TYPES)
        return MatrixCursor(columns).apply { addRow(columns.map {
            when (it) {
                DocumentsContract.Root.COLUMN_ROOT_ID -> "fixtures"
                DocumentsContract.Root.COLUMN_DOCUMENT_ID -> "root"
                DocumentsContract.Root.COLUMN_TITLE -> "CoolTool fixtures"
                DocumentsContract.Root.COLUMN_FLAGS -> DocumentsContract.Root.FLAG_LOCAL_ONLY
                DocumentsContract.Root.COLUMN_MIME_TYPES -> "text/plain"
                else -> null
            }
        }) }
    }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        queryDocument("ok", projection)
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        if (documentId == "hangquery") SystemClock.sleep(20_000)
        val columns = projection ?: arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS)
        return MatrixCursor(columns).apply {
            addRow(columns.map {
                when (it) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> documentId
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME -> "$documentId.txt"
                    DocumentsContract.Document.COLUMN_MIME_TYPE -> if (documentId == "root") DocumentsContract.Document.MIME_TYPE_DIR else "text/plain"
                    DocumentsContract.Document.COLUMN_FLAGS -> if (documentId == "virtual") DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT else 0
                    else -> null
                }
            })
        }
    }
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        check(mode == "r")
        if (documentId == "denied") throw SecurityException("Synthetic revoked access")
        if (documentId == "hangopen") SystemClock.sleep(20_000)
        if (documentId == "pipe") {
            val pipe = ParcelFileDescriptor.createPipe()
            pipe[1].close()
            return pipe[0]
        }
        val file = File(requireNotNull(context).filesDir, "custom-fixture-$documentId")
        file.writeBytes(when (documentId) {
            "oversize" -> ByteArray(4097) { '1'.code.toByte() }
            "badutf8" -> byteArrayOf(0xC3.toByte(), 0x28)
            else -> "value=12.5\n".toByteArray()
        })
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
