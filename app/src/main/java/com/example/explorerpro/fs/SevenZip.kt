// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.IOException

/**
 * 7-Zip archives (.7z), read with Apache Commons Compress (Apache 2.0 licence). As with the other formats,
 * a row inside the archive is listed, opened and extracted without unpacking the whole archive first.
 * Password-protected archives are reported clearly instead of failing with a stack trace.
 */
object SevenZip {

    class Item(val name: String, val dir: Boolean, val size: Long, val time: Long)

    fun handles(name: String): Boolean = name.lowercase().endsWith(".7z")

    /** Every entry. Folder names end with "/", as in ZIP files, so [Archives] can tell folders apart. */
    fun index(file: File): List<Item> = guarded {
        open(file).use { sz ->
            sz.entries.map { e -> Item(normalized(e), e.isDirectory, maxOf(e.size, 0L), modified(e)) }
        }
    }

    /** Unpacks the entries that [wanted] selects into [dstDir]. [rel] maps an entry name to its path inside [dstDir]. */
    fun extract(archive: File, wanted: (String) -> Boolean, rel: (String) -> String, dstDir: File, t: FileOps.Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        guarded {
            open(archive).use { sz ->
                var entry = sz.nextEntry
                while (entry != null) {
                    val name = normalized(entry)
                    val path = rel(name)
                    if (wanted(name) && path.isNotEmpty()) {
                        t.label(path)
                        val target = File(dstDir, path)
                        val canonical = target.canonicalPath
                        // Zip-slip protection, the same rule ZIP and TAR use: never write outside the destination.
                        if (canonical != root && !canonical.startsWith(root + File.separator)) {
                            throw SecurityException("Blocked unsafe path: $name")
                        }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            sz.getInputStream(entry).use { input ->
                                target.outputStream().use { out -> FileOps.pump(input, out, t) }
                            }
                            val time = modified(entry)
                            if (time > 0) target.setLastModified(time)
                        }
                    }
                    entry = sz.nextEntry
                }
            }
        }
    }

    /** Writes one file of the archive to [out]. */
    fun readTo(file: File, inner: String, out: File) {
        guarded {
            open(file).use { sz ->
                var entry = sz.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && normalized(entry) == inner) {
                        sz.getInputStream(entry).use { input ->
                            out.outputStream().use { o -> FileOps.pump(input, o, FileOps.NoTicker) }
                        }
                        return
                    }
                    entry = sz.nextEntry
                }
            }
        }
        throw IOException("Not found: $inner")
    }

    // The File constructor is deprecated in favour of a builder. Both read the same archives.
    @Suppress("DEPRECATION")
    private fun open(file: File): SevenZFile = guarded { SevenZFile(file) }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: PasswordRequiredException) {
        throw IOException("This 7z archive is password protected", e)
    }

    private fun normalized(e: SevenZArchiveEntry): String {
        val name = e.name.replace('\\', '/').trimStart('/')
        return if (e.isDirectory) name.trimEnd('/') + "/" else name
    }

    private fun modified(e: SevenZArchiveEntry): Long = e.lastModifiedDate?.time ?: 0L
}
