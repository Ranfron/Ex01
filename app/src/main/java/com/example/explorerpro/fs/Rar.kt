// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.github.junrar.Archive
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * RAR archives (.rar), read with junrar. Listed, browsed and extracted like the other formats. RAR 4 and most RAR 5
 * archives work. A password-protected or damaged RAR is reported with a plain message, not a crash.
 *
 * RAR has no index at a known position, so one file inside it is read by walking the archive up to that file.
 * That is slower than ZIP for a single file, and is the reason RAR previews are cached like the 7z ones.
 */
object Rar {

    class Item(val name: String, val dir: Boolean, val size: Long, val time: Long)

    fun handles(name: String): Boolean = name.lowercase().endsWith(".rar")

    /** Every entry. Folder names end with "/", as in ZIP files, so [Archives] can tell folders apart. */
    fun index(file: File): List<Item> = open(file).use { a ->
        a.fileHeaders.map { h ->
            Item(normalized(h.fileName, h.isDirectory), h.isDirectory, if (h.isDirectory) 0L else h.fullUnpackSize, modified(h.mTime?.time))
        }
    }

    /** Unpacks the entries that [wanted] selects into [dstDir]. [rel] maps an entry name to its path inside [dstDir]. */
    fun extract(archive: File, wanted: (String) -> Boolean, rel: (String) -> String, dstDir: File, t: FileOps.Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        open(archive).use { a ->
            for (h in a.fileHeaders) {
                val name = normalized(h.fileName, h.isDirectory)
                val path = rel(name)
                if (!wanted(name) || path.isEmpty()) continue
                t.label(path)
                val target = File(dstDir, path)
                val canonical = target.canonicalPath
                // Zip-slip protection, the same rule ZIP, TAR and 7z use: never write outside the destination.
                if (canonical != root && !canonical.startsWith(root + File.separator)) {
                    throw SecurityException("Blocked unsafe path: $name")
                }
                if (h.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out -> a.extractFile(h, TickingStream(out, t)) }
                    val time = modified(h.mTime?.time)
                    if (time > 0) target.setLastModified(time)
                }
            }
        }
    }

    /** Writes one file of the archive to [out]. */
    fun readTo(file: File, inner: String, out: File) {
        open(file).use { a ->
            val h = a.fileHeaders.firstOrNull { !it.isDirectory && normalized(it.fileName, false) == inner }
                ?: throw IOException("Not found: $inner")
            out.outputStream().use { o -> a.extractFile(h, o) }
        }
    }

    /** junrar reports every problem as its own exception type; they all become one IOException with a clear message. */
    private fun open(file: File): Archive = try {
        Archive(file)
    } catch (e: Exception) {
        throw IOException("This RAR archive cannot be read (it may be password-protected, damaged or a version not supported yet)", e)
    }

    private fun normalized(rawName: String, dir: Boolean): String {
        val name = rawName.replace('\\', '/').trimStart('/')
        return if (dir) name.trimEnd('/') + "/" else name
    }

    private fun modified(millis: Long?): Long = millis ?: 0L

    /** Counts the bytes that junrar writes, so the progress bar and cancel still work during a RAR extraction. */
    private class TickingStream(private val out: OutputStream, private val t: FileOps.Ticker) : OutputStream() {
        override fun write(b: Int) {
            out.write(b)
            t.tick(1L)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            t.tick(len.toLong())
        }

        override fun flush() = out.flush()

        override fun close() = out.close()
    }
}
