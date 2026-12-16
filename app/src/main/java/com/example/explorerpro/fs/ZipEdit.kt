// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.io.IOException

/**
 * Changing a ZIP in place (zip4j): files and folders are added, entries are taken out. Only ZIP can be changed this way;
 * a 7z, RAR or tar is read-only. zip4j writes the new archive to a temporary file and replaces the old one when it is
 * done, so a failure leaves the original as it was.
 */
object ZipEdit {

    /** True for a plain ZIP: not password protected, not in pieces. (A protected ZIP can lose entries but not gain them.) */
    fun canEdit(archive: File): Boolean =
        archive.isFile && archive.canWrite() && archive.name.lowercase().endsWith(".zip") && !EncryptedZip.needsZip4j(archive)

    /** The header names that [inners] stand for: each name itself, and for a folder everything under it. */
    fun namesToRemove(allNames: List<String>, inners: List<String>): List<String> {
        val wanted = inners.map { it.trimEnd('/') }.filter { it.isNotEmpty() }
        return allNames.filter { name ->
            val n = name.trimEnd('/')
            wanted.any { n == it || n.startsWith("$it/") }
        }
    }

    /** Takes [inners] (names inside the archive; a folder takes everything in it) out of [archive]. */
    fun remove(archive: File, inners: List<String>) {
        if (!archive.canWrite()) throw IOException("${archive.name} cannot be changed")
        val zip = ZipFile(archive)
        val names = namesToRemove(zip.fileHeaders.map { it.fileName }, inners)
        if (names.isEmpty()) return
        zip.removeFiles(names)
    }

    /**
     * Adds [files] (folders with everything in them) to [archive], into the folder [inner] of it ("" for the top).
     * A file of the same name is replaced.
     */
    fun add(archive: File, files: List<File>, inner: String, t: FileOps.Ticker) {
        if (!canEdit(archive)) throw IOException("${archive.name} cannot be changed")
        val zip = ZipFile(archive)
        val root = inner.trim('/')
        val outPath = archive.canonicalPath
        for (f in files) {
            if (FileOps.isSymlink(f) || f.canonicalPath == outPath) continue
            t.label(f.name)
            t.tick(0)
            val params = ZipParameters().apply {
                compressionMethod = CompressionMethod.DEFLATE
                if (root.isNotEmpty()) rootFolderNameInZip = root
            }
            if (f.isDirectory) zip.addFolder(f, params) else zip.addFile(f, params)
        }
    }
}
