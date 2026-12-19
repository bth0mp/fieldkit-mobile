package com.bth0mp.fieldkit.mobile

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document

internal data class ZimEntry(val id: String, val name: String, val directory: Boolean = false)
internal data class ZimScan(val books: List<ZimEntry>, val truncated: Boolean)
internal data class ZimFolder(val tree: Uri, val name: String, val books: List<LinkedBook>,
                              val unavailable: Boolean = false, val truncated: Boolean = false)

internal fun trackedZims(previous: Set<String>, visible: Set<String>, truncated: Boolean) =
    if (truncated) previous + visible else visible

internal fun scanZims(rows: Sequence<ZimEntry>): ZimScan {
    val found = rows.filter { row ->
        !row.directory && row.id.isNotBlank() && row.name.length in 5..255 && row.name.endsWith(".zim", true) &&
            row.name.none { it == '/' || it == '\\' || it.isISOControl() }
    }.distinctBy { it.id }.take(257).toList()
    return ZimScan(found.take(256).sortedBy { it.name.lowercase() }, found.size > 256)
}

// Reads only the selected level and opens no archive: no copies, no subfolders. LibraryModel then opens each
// listed archive once per refresh, start-up included, to read its header and first block type, so a file in
// a format the reader cannot use is marked with the reason.
internal fun ContentResolver.readZimFolder(tree: Uri, name: String): ZimFolder {
    val children = Docs.buildChildDocumentsUriUsingTree(tree, Docs.getTreeDocumentId(tree))
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    val scan = requireNotNull(query(children, columns, null, null, null)).use { cursor ->
        check(!cursor.extras.getBoolean(Docs.EXTRA_LOADING) && !cursor.extras.containsKey(Docs.EXTRA_ERROR))
        val id = cursor.getColumnIndexOrThrow(columns[0])
        val label = cursor.getColumnIndexOrThrow(columns[1])
        val mime = cursor.getColumnIndexOrThrow(columns[2])
        scanZims(sequence {
            while (cursor.moveToNext()) yield(ZimEntry(cursor.getString(id).orEmpty(), cursor.getString(label).orEmpty(),
                cursor.getString(mime) == Document.MIME_TYPE_DIR))
        })
    }
    val books = scan.books.map { LinkedBook(Docs.buildDocumentUriUsingTree(tree, it.id), it.name, name) }
    return ZimFolder(tree, name, books, truncated = scan.truncated)
}
