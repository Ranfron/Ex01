// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.docs

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import com.example.explorerpro.R
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.util.AppLock
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets the system file picker (Files, Gallery, the document chooser of other apps) browse the phone's storage
 * through ExplorerPro. Read-only, only inside the primary storage, and closed while the app lock is on.
 * The provider is protected by the MANAGE_DOCUMENTS permission, so only the system picker can call it.
 */
class ExplorerDocumentsProvider : DocumentsProvider() {

    companion object {
        private const val ROOT_ID = "explorerpro-primary"
        private const val LOCKED_MESSAGE = "ExplorerPro is locked. Open the app and unlock it first."
        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_MIME_TYPES, Root.COLUMN_FLAGS, Root.COLUMN_ICON,
            Root.COLUMN_TITLE, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_AVAILABLE_BYTES
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE
        )
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        val ctx = context ?: return cursor
        if (AppLock.needed(ctx)) return cursor // locked: nothing is offered
        val root = Volumes.primaryRoot()
        cursor.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_DOCUMENT_ID, root.absolutePath)
            add(Root.COLUMN_TITLE, ctx.getString(R.string.docs_root_title))
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_ICON, R.drawable.ic_storage)
            add(Root.COLUMN_AVAILABLE_BYTES, root.freeSpace)
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        checkUnlocked()
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        addDocument(cursor, resolve(documentId))
        return cursor
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?): Cursor {
        checkUnlocked()
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        resolve(parentDocumentId).listFiles()
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            ?.forEach { addDocument(cursor, it) }
        return cursor
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        checkUnlocked()
        if (mode != "r" && mode != "rt") throw FileNotFoundException("read only")
        val file = resolve(documentId)
        if (file.isDirectory) throw FileNotFoundException("a folder cannot be opened as a file")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun checkUnlocked() {
        val ctx = context ?: return
        if (AppLock.needed(ctx)) throw SecurityException(LOCKED_MESSAGE)
    }

    /** Answers only for paths inside the primary storage, after both sides are made canonical. */
    private fun resolve(documentId: String): File {
        val file = File(documentId).canonicalFile
        val root = Volumes.primaryRoot().canonicalFile
        if (!PathGuard.isInside(root.path, file.path)) throw FileNotFoundException("outside the shared storage")
        if (!file.exists()) throw FileNotFoundException("missing")
        return file
    }

    private fun addDocument(cursor: MatrixCursor, file: File) {
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, file.path)
            add(Document.COLUMN_DISPLAY_NAME, file.name.ifEmpty { file.path })
            add(Document.COLUMN_MIME_TYPE, if (file.isDirectory) Document.MIME_TYPE_DIR else FileKinds.mime(file.name))
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, 0)
            add(Document.COLUMN_SIZE, if (file.isDirectory) null else file.length())
        }
    }
}
