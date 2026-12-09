// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.InputStream
import java.io.OutputStream

/** One document inside a granted folder, as the provider describes it. */
data class DocEntry(
    val id: String,
    val name: String,
    val isDir: Boolean,
    val size: Long?,
    val modified: Long
)

/**
 * The document operations the copy and the browser need, by document id. The app implements it on the system's
 * ContentResolver (DocumentsStore); the unit tests implement it in memory. Keeping it an interface is what lets the
 * rules be tested on the JVM.
 */
interface DocStore {
    fun children(parentId: String): List<DocEntry>
    fun childNames(parentId: String): Set<String> = children(parentId).map { it.name }.toSet()
    fun info(docId: String): DocEntry?
    fun createDir(parentId: String, name: String): String
    fun createFile(parentId: String, mime: String, name: String): String
    fun openInput(docId: String): InputStream
    fun openOutput(docId: String): OutputStream

    /** The size the provider reports for the document, or null when it does not know it. */
    fun size(docId: String): Long?

    /** Gives the document a new name and returns its id. Throws when the provider cannot rename it. */
    fun rename(docId: String, newName: String): String

    /** Deletes the document and what is inside it. False when it could not be deleted. */
    fun delete(docId: String): Boolean
}
