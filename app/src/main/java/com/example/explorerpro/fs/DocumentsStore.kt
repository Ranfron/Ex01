// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The DocStore of a folder granted with the system picker, on top of the ContentResolver. */
class DocumentsStore(private val resolver: ContentResolver, private val tree: Uri) : DocStore {

    companion object {
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
        )
    }

    private fun uriOf(docId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    private fun idOf(created: Uri?, name: String): String =
        DocumentsContract.getDocumentId(created ?: throw IOException("could not create $name"))

    private fun rowOf(c: Cursor): DocEntry {
        val size = if (c.isNull(3)) null else c.getLong(3).takeIf { it >= 0L }
        val modified = if (c.isNull(4)) 0L else c.getLong(4)
        return DocEntry(
            id = c.getString(0),
            name = c.getString(1) ?: "",
            isDir = c.getString(2) == Document.MIME_TYPE_DIR,
            size = size,
            modified = modified
        )
    }

    override fun children(parentId: String): List<DocEntry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val out = ArrayList<DocEntry>()
        resolver.query(uri, COLUMNS, null, null, null)?.use { c ->
            while (c.moveToNext()) out.add(rowOf(c))
        }
        return out
    }

    override fun info(docId: String): DocEntry? = runCatching {
        resolver.query(uriOf(docId), COLUMNS, null, null, null)?.use { c ->
            if (c.moveToFirst()) rowOf(c) else null
        }
    }.getOrNull()

    override fun createDir(parentId: String, name: String): String =
        idOf(DocumentsContract.createDocument(resolver, uriOf(parentId), Document.MIME_TYPE_DIR, name), name)

    override fun createFile(parentId: String, mime: String, name: String): String =
        idOf(DocumentsContract.createDocument(resolver, uriOf(parentId), mime, name), name)

    override fun openInput(docId: String): InputStream =
        resolver.openInputStream(uriOf(docId)) ?: throw IOException("cannot read this document")

    override fun openOutput(docId: String): OutputStream =
        resolver.openOutputStream(uriOf(docId)) ?: throw IOException("cannot write this document")

    override fun size(docId: String): Long? = runCatching {
        resolver.query(uriOf(docId), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    override fun rename(docId: String, newName: String): String {
        val renamed = DocumentsContract.renameDocument(resolver, uriOf(docId), newName)
            ?: throw IOException("this provider cannot rename the document")
        return DocumentsContract.getDocumentId(renamed)
    }

    override fun delete(docId: String): Boolean =
        runCatching { DocumentsContract.deleteDocument(resolver, uriOf(docId)) }.getOrDefault(false)
}
