// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.File
import java.io.IOException

/**
 * 7-Zip archives (.7z), read with Apache Commons Compress (Apache 2.0 licence). As with the other formats,
 * a row inside the archive is listed, opened and extracted without unpacking the whole archive first.
 * Password-protected archives raise [ArchivePasswordRequired]; the screens ask for the password (kept in
 * [ArchivePasswords]) and try again.
 */
object SevenZip {

    class Item(val name: String, val dir: Boolean, val size: Long, val time: Long)

    fun handles(name: String): Boolean = name.lowercase().endsWith(".7z")

    /** Every entry. Folder names end with "/", as in ZIP files, so [Archives] can tell folders apart. */
    fun index(file: File): List<Item> = guarded(file) {
        open(file).use { sz ->
            sz.entries.map { e -> Item(normalized(e), e.isDirectory, maxOf(e.size, 0L), modified(e)) }
        }
    }

    /** Unpacks the entries that [wanted] selects into [dstDir]. [rel] maps an entry name to its path inside [dstDir]. */
    fun extract(archive: File, wanted: (String) -> Boolean, rel: (String) -> String, dstDir: File, t: FileOps.Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        guarded(archive) {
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

    /** A new .7z (LZMA2) with [files]; folders are kept, links skipped. A half-written archive is the caller's to delete. */
    fun create(files: List<File>, out: File, t: FileOps.Ticker) {
        val outPath = out.canonicalPath
        SevenZOutputFile(out).use { sz ->
            val buf = ByteArray(64 * 1024)
            fun add(f: File, name: String) {
                if (FileOps.isSymlink(f) || f.canonicalPath == outPath) return
                t.tick(0)
                val entry = sz.createArchiveEntry(f, name)
                sz.putArchiveEntry(entry)
                if (f.isDirectory) {
                    sz.closeArchiveEntry()
                    f.listFiles()?.sortedBy { it.name }?.forEach { add(it, "$name/${it.name}") }
                } else {
                    f.inputStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            sz.write(buf, 0, n)
                            t.tick(n.toLong())
                        }
                    }
                    sz.closeArchiveEntry()
                }
            }
            for (f in files) {
                t.label(f.name)
                add(f, f.name)
            }
            sz.finish()
        }
    }

    /**
     * Writes [out] from [source]: the entries that [keep] accepts, then [added] (entry name to file; folder names end
     * with "/"). Everything is compressed again. Used by [ArchiveEdit]. A protected archive is refused, because
     * writing it again would leave its files unprotected.
     */
    @Suppress("DEPRECATION")
    fun rewrite(source: File, out: File, keep: (String) -> Boolean, added: Map<String, File>, t: FileOps.Ticker) {
        try {
            SevenZFile(source).use { sz ->
                SevenZOutputFile(out).use { w ->
                    val buf = ByteArray(64 * 1024)
                    fun copy(input: java.io.InputStream) {
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            w.write(buf, 0, n)
                            t.tick(n.toLong())
                        }
                    }
                    var entry = sz.nextEntry
                    while (entry != null) {
                        t.tick(0)
                        if (keep(normalized(entry))) {
                            val same = SevenZArchiveEntry()
                            same.name = entry.name
                            same.isDirectory = entry.isDirectory
                            if (entry.hasLastModifiedDate) same.setLastModifiedDate(entry.lastModifiedDate)
                            w.putArchiveEntry(same)
                            if (!entry.isDirectory) sz.getInputStream(entry).use { copy(it) }
                            w.closeArchiveEntry()
                        }
                        entry = sz.nextEntry
                    }
                    for ((name, file) in added) {
                        t.label(file.name)
                        t.tick(0)
                        val fresh = w.createArchiveEntry(file, name.trimEnd('/'))
                        w.putArchiveEntry(fresh)
                        if (!file.isDirectory) file.inputStream().use { copy(it) }
                        w.closeArchiveEntry()
                    }
                    w.finish()
                }
            }
        } catch (e: PasswordRequiredException) {
            throw IOException("A password-protected 7z cannot be changed")
        }
    }

    /** Writes one file of the archive to [out]. */
    fun readTo(file: File, inner: String, out: File) {
        guarded(file) {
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
    private fun open(file: File): SevenZFile = guarded(file) {
        val password = ArchivePasswords.get(file)
        if (password == null) SevenZFile(file) else SevenZFile(file, password.toCharArray())
    }

    /**
     * No password where one is needed becomes [ArchivePasswordRequired]. When a password was given and the data still
     * cannot be read (a wrong password gives checksum or decoder errors, not one clear message), that is reported as a
     * wrong password, so the screen asks again. A full disk is the one read problem that is not.
     */
    private inline fun <T> guarded(file: File, block: () -> T): T = try {
        block()
    } catch (e: ArchivePasswordRequired) {
        throw e
    } catch (e: PasswordRequiredException) {
        throw ArchivePasswordRequired(file, false, e)
    } catch (e: IOException) {
        if (ArchivePasswords.get(file) != null && !ArchivePasswords.isDiskProblem(e)) throw ArchivePasswords.wrong(file, e)
        throw e
    }

    private fun normalized(e: SevenZArchiveEntry): String {
        val name = e.name.replace('\\', '/').trimStart('/')
        return if (e.isDirectory) name.trimEnd('/') + "/" else name
    }

    private fun modified(e: SevenZArchiveEntry): Long = e.lastModifiedDate?.time ?: 0L
}
