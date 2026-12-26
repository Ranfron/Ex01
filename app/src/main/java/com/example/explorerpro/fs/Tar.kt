// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * .tar, .tar.gz, .tgz and single .gz files, without any library (bzip2, xz and LZ4 use Commons Compress). Reading understands the usual
 * dialects (ustar, GNU long names, PAX headers, base-256 sizes); writing makes standard ustar / PAX
 * archives that every tar program opens. Links, devices and other special entries are skipped on
 * purpose: they are never created when unpacking.
 */
object Tar {

    /** One entry. [name] has no leading "./" and a folder ends with "/". [time] is in milliseconds (0 = unknown). */
    class Item(val name: String, val dir: Boolean, val size: Long, val time: Long)

    private const val BLOCK = 512
    private const val MAX_META = 1 shl 20 // PAX / long-name data is never bigger than this

    fun isTar(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".tar") || n.endsWith(".tar.gz") || n.endsWith(".tgz") ||
            n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz") ||
            n.endsWith(".tar.xz") || n.endsWith(".txz") || n.endsWith(".tar.lz4") || n.endsWith(".tlz4") ||
            n.endsWith(".tar.zst") || n.endsWith(".tzst")
    }

    /** A lone compressed file (.gz, .bz2, .xz, .lz4 or .zst): one file, not an archive of several. */
    fun isGzipOnly(name: String): Boolean = suffixOf(name).isNotEmpty() && !isTar(name)

    fun handles(name: String): Boolean = isTar(name) || isGzipOnly(name)

    // ───────────────────────────── reading ─────────────────────────────

    /**
     * Opens the file. Gzip, bzip2 and xz are recognised by their first bytes, whatever the name says;
     * anything else is read as it is.
     */
    private fun open(file: File): InputStream {
        val raw = BufferedInputStream(FileInputStream(file), 64 * 1024)
        val head = ByteArray(6)
        raw.mark(8)
        var n = 0
        while (n < head.size) {
            val got = raw.read(head, n, head.size - n)
            if (got < 0) break
            n += got
        }
        raw.reset()
        fun at(i: Int, b: Int): Boolean = n > i && head[i] == b.toByte()
        return when {
            at(0, 0x1f) && at(1, 0x8b) -> GZIPInputStream(raw, 64 * 1024)
            at(0, 'B'.code) && at(1, 'Z'.code) && at(2, 'h'.code) ->
                org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(raw)
            at(0, 0xFD) && at(1, '7'.code) && at(2, 'z'.code) && at(3, 'X'.code) && at(4, 'Z'.code) && at(5, 0) ->
                org.apache.commons.compress.compressors.xz.XZCompressorInputStream(raw)
            // LZ4 frame: 04 22 4D 18 (the format of the lz4 command line tool)
            at(0, 0x04) && at(1, 0x22) && at(2, 0x4D) && at(3, 0x18) ->
                org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream(raw)
            // Zstandard frame: 28 B5 2F FD (needs the zstd-jni library, which carries its own native code)
            at(0, 0x28) && at(1, 0xB5) && at(2, 0x2F) && at(3, 0xFD) ->
                org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream(raw)
            else -> raw
        }
    }

    private class Header(val name: String, val dir: Boolean, val size: Long, val time: Long, val type: Char) {
        val regular: Boolean get() = !dir && (type == '0' || type == '\u0000' || type == '7')
    }

    /** Reads the entries one after another. Call [next], then read the data or [finishEntry]. */
    private class Reader(private val input: InputStream) {
        private val block = ByteArray(BLOCK)
        private var remaining = 0L
        private var padding = 0L

        private fun readFully(buf: ByteArray, off: Int, len: Int): Boolean {
            var got = 0
            while (got < len) {
                val n = input.read(buf, off + got, len - got)
                if (n < 0) return false // the archive stops here (a cut-off block counts as the end)
                got += n
            }
            return true
        }

        private fun skipFully(count: Long) {
            var left = count
            val trash = ByteArray(8192)
            while (left > 0) {
                val n = input.skip(left)
                if (n > 0) {
                    left -= n
                } else {
                    val r = input.read(trash, 0, minOf(trash.size.toLong(), left).toInt())
                    if (r < 0) throw IOException("The archive ends too early")
                    left -= r
                }
            }
        }

        private fun readData(size: Long): ByteArray {
            if (size < 0 || size > MAX_META) throw IOException("Unreasonable header size")
            val data = ByteArray(size.toInt())
            var got = 0
            while (got < data.size) {
                val n = input.read(data, got, data.size - got)
                if (n < 0) throw IOException("The archive ends too early")
                got += n
            }
            skipFully(((BLOCK - size % BLOCK) % BLOCK))
            return data
        }

        /** The next real entry, or null at the end of the archive. */
        fun next(): Header? {
            finishEntry()
            var pendingName: String? = null
            var pendingSize = -1L
            var pendingTime = -1L
            while (true) {
                if (!readFully(block, 0, BLOCK)) return null
                if (block.all { it == 0.toByte() }) return null // the end marker

                val stored = parseNumeric(block, 148, 8)
                var sum = 0L
                for (i in 0 until BLOCK) sum += if (i in 148..155) 32 else (block[i].toInt() and 0xff)
                if (sum != stored) throw IOException("This is not a valid tar archive")

                val type = (block[156].toInt() and 0xff).toChar()
                var size = parseNumeric(block, 124, 12)
                var name = cString(block, 0, 100)
                // only POSIX "ustar\0" has a prefix field; the old GNU format ("ustar  ") uses those bytes for other things
                val ustar = cString(block, 257, 6) == "ustar"
                if (ustar) {
                    val prefix = cString(block, 345, 155)
                    if (prefix.isNotEmpty()) name = "$prefix/$name"
                }
                var time = parseNumeric(block, 136, 12) * 1000L

                when (type) {
                    'x' -> { // PAX: the next entry's real name, size and time
                        for ((k, v) in parsePax(readData(size))) {
                            when (k) {
                                "path" -> pendingName = v
                                "size" -> v.toLongOrNull()?.let { pendingSize = it }
                                "mtime" -> v.toDoubleOrNull()?.let { pendingTime = (it * 1000.0).toLong() }
                            }
                        }
                    }

                    'g' -> readData(size) // global PAX header: nothing we need
                    'L' -> pendingName = String(readData(size), Charsets.UTF_8).trimEnd('\u0000') // GNU long name
                    'K' -> readData(size) // GNU long link name
                    else -> {
                        pendingName?.let { name = it }
                        if (pendingSize >= 0) size = pendingSize
                        if (pendingTime >= 0) time = pendingTime
                        val dir = type == '5' || name.endsWith("/")
                        var clean = name
                        while (clean.startsWith("./")) clean = clean.substring(2)
                        clean = clean.trimStart('/')
                        if (dir && !clean.endsWith("/")) clean += "/"
                        // links and devices carry no data we would read; plain files and folders do
                        remaining = if (type == '1' || type == '2' || type == '3' || type == '4' || type == '6') 0L else size
                        padding = (BLOCK - remaining % BLOCK) % BLOCK
                        return Header(clean, dir, size, time, type)
                    }
                }
            }
        }

        /** Reads some of the current entry's data (-1 when it is all read). */
        fun read(buf: ByteArray): Int {
            if (remaining <= 0L) return -1
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw IOException("The archive ends too early")
            remaining -= n
            return n
        }

        /** Skips what is left of the current entry (and the padding after it). */
        fun finishEntry() {
            val left = remaining + padding
            remaining = 0L
            padding = 0L
            if (left > 0) skipFully(left)
        }

        fun close() = input.close()
    }

    private fun cString(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    /** Octal text, or (high bit set) a big-endian binary number for sizes of 8 GB and more. */
    private fun parseNumeric(b: ByteArray, off: Int, len: Int): Long {
        if (b[off].toInt() and 0x80 != 0) {
            if (b[off].toInt() and 0x40 != 0) return 0L // negative: not a size or time we can use
            var v = (b[off].toInt() and 0x3f).toLong()
            for (i in 1 until len) v = (v shl 8) or (b[off + i].toLong() and 0xff)
            return v
        }
        var v = 0L
        var started = false
        for (i in off until off + len) {
            val c = b[i].toInt()
            if (c in '0'.code..'7'.code) {
                v = v * 8 + (c - '0'.code)
                started = true
            } else if (started || c == 0) {
                break
            } // leading spaces are skipped
        }
        return v
    }

    /** "<length> key=value\n" records. */
    private fun parsePax(data: ByteArray): Map<String, String> {
        val out = HashMap<String, String>()
        var pos = 0
        while (pos < data.size) {
            var sp = pos
            while (sp < data.size && data[sp] != ' '.code.toByte()) sp++
            val length = String(data, pos, sp - pos, Charsets.US_ASCII).toIntOrNull() ?: break
            if (length <= 0 || pos + length > data.size) break
            val record = String(data, sp + 1, pos + length - sp - 2, Charsets.UTF_8) // without the final "\n"
            val eq = record.indexOf('=')
            if (eq > 0) out[record.substring(0, eq)] = record.substring(eq + 1)
            pos += length
        }
        return out
    }

    // one parsed listing is kept, so opening folder after folder in a big .tar.gz does not unpack it each time
    private var cachedKey = ""
    private var cachedItems: List<Item> = emptyList()

    /** Every entry of the archive. A .tar.gz has to be unpacked once to read it, so the last result is kept. */
    @Synchronized
    fun index(file: File): List<Item> {
        val key = "${file.path}|${file.length()}|${file.lastModified()}"
        if (key == cachedKey) return cachedItems

        val items = ArrayList<Item>()
        if (isGzipOnly(file.name)) {
            items.add(Item(gzipInnerName(file), false, gzipSize(file), file.lastModified()))
        } else {
            val r = Reader(open(file))
            try {
                while (true) {
                    val h = r.next() ?: break
                    if (h.dir || h.regular) items.add(Item(h.name, h.dir, h.size, h.time))
                }
            } finally {
                r.close()
            }
        }
        cachedKey = key
        cachedItems = items
        return items
    }

    /** The stream of one compressed file (.gz, .bz2, .xz or .lz4), decompressed. */
    private fun openSingle(file: File): InputStream {
        val buffered = BufferedInputStream(FileInputStream(file), 64 * 1024)
        return when (suffixOf(file.name)) {
            ".bz2" -> org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(buffered)
            ".xz" -> org.apache.commons.compress.compressors.xz.XZCompressorInputStream(buffered)
            ".lz4" -> org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream(buffered)
            ".zst" -> org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream(buffered)
            else -> GZIPInputStream(buffered)
        }
    }

    /** The compression suffix of a single file, or "" when there is none. */
    private fun suffixOf(name: String): String =
        listOf(".bz2", ".xz", ".gz", ".lz4", ".zst").firstOrNull { name.lowercase().endsWith(it) } ?: ""

    private fun gzipInnerName(file: File): String =
        file.name.substring(0, file.name.length - suffixOf(file.name).length).ifEmpty { "file" }

    /** The unpacked size of a .gz is stored in its last four bytes (modulo 4 GB). */
    private fun gzipSize(file: File): Long {
        // Only gzip keeps the unpacked size at the end of the file; bzip2 and xz do not, so the size stays unknown.
        if (!file.name.lowercase().endsWith(".gz") || file.length() < 18) return 0L
        RandomAccessFile(file, "r").use { f ->
            f.seek(f.length() - 4)
            val b = ByteArray(4)
            f.readFully(b)
            return (b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) or
                ((b[2].toLong() and 0xff) shl 16) or ((b[3].toLong() and 0xff) shl 24)
        }
    }

    /**
     * Unpacks the entries for which [wanted] is true into [dstDir]; [rel] turns an archive name into the
     * path below [dstDir] (an empty result skips the entry). Nothing is ever written outside [dstDir].
     */
    fun extract(file: File, wanted: (String) -> Boolean, rel: (String) -> String, dstDir: File, t: FileOps.Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath

        if (isGzipOnly(file.name)) {
            val name = gzipInnerName(file)
            if (!wanted(name)) return
            val r = rel(name)
            if (r.isEmpty()) return
            t.label(r)
            val target = safeTarget(dstDir, root, r, name)
            openSingle(file).use { input ->
                FileOutputStream(target).use { output -> FileOps.pump(input, output, t) }
            }
            if (file.lastModified() > 0) target.setLastModified(file.lastModified())
            return
        }

        val reader = Reader(open(file))
        try {
            val buf = ByteArray(64 * 1024)
            while (true) {
                val h = reader.next() ?: break
                if (!(h.dir || h.regular) || !wanted(h.name)) continue // finishEntry runs inside next()
                val r = rel(h.name)
                if (r.isEmpty()) continue
                t.label(r)
                val target = safeTarget(dstDir, root, r, h.name)
                if (h.dir) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    try {
                        FileOutputStream(target).use { output ->
                            while (true) {
                                val n = reader.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                t.tick(n.toLong())
                            }
                        }
                    } catch (e: Throwable) {
                        target.delete() // no half-written file
                        throw e
                    }
                    if (h.time > 0) target.setLastModified(h.time)
                }
            }
        } finally {
            reader.close()
        }
    }

    private fun safeTarget(dstDir: File, root: String, rel: String, original: String): File {
        val target = File(dstDir, rel)
        val p = target.canonicalPath
        if (p != root && !p.startsWith(root + File.separator)) {
            throw SecurityException("Blocked unsafe path: $original")
        }
        return target
    }

    /** One file of the archive, copied to [out]. */
    fun readTo(file: File, inner: String, out: File) {
        if (isGzipOnly(file.name)) {
            if (inner != gzipInnerName(file)) throw IOException("Not found: $inner")
            openSingle(file).use { input ->
                out.outputStream().use { output -> FileOps.pump(input, output, FileOps.NoTicker) }
            }
            return
        }
        val reader = Reader(open(file))
        try {
            val buf = ByteArray(64 * 1024)
            while (true) {
                val h = reader.next() ?: break
                if (!h.regular || h.name != inner) continue
                out.outputStream().use { output ->
                    while (true) {
                        val n = reader.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                    }
                }
                return
            }
        } finally {
            reader.close()
        }
        throw IOException("Not found: $inner")
    }

    // ───────────────────────────── writing ─────────────────────────────

    /** How a new .tar is compressed. */
    enum class Packing { NONE, GZIP, BZIP2, XZ, LZ4, ZSTD }

    /** The packing that a name asks for (".tar.xz" gives XZ), or null when the name is not a tar name. */
    fun packingFor(name: String): Packing? {
        val n = name.lowercase()
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> Packing.GZIP
            n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz") -> Packing.BZIP2
            n.endsWith(".tar.xz") || n.endsWith(".txz") -> Packing.XZ
            n.endsWith(".tar.lz4") || n.endsWith(".tlz4") -> Packing.LZ4
            n.endsWith(".tar.zst") || n.endsWith(".tzst") -> Packing.ZSTD
            n.endsWith(".tar") -> Packing.NONE
            else -> null
        }
    }

    fun create(files: List<File>, out: File, gzip: Boolean, t: FileOps.Ticker) =
        create(files, out, if (gzip) Packing.GZIP else Packing.NONE, t)

    /** Packs [files] (folders with everything in them) into [out]. A half-written archive is the caller's to delete. */
    fun create(files: List<File>, out: File, packing: Packing, t: FileOps.Ticker) {
        val outPath = out.canonicalPath
        packed(out, packing).use { w ->
            val buf = ByteArray(64 * 1024)

            fun add(f: File, entry: String) {
                if (FileOps.isSymlink(f) || f.canonicalPath == outPath) return
                t.tick(0)
                val seconds = f.lastModified() / 1000L
                if (f.isDirectory) {
                    writeHeader(w, "$entry/", 0L, seconds, '5')
                    f.listFiles()?.sortedBy { it.name }?.forEach { add(it, "$entry/${it.name}") }
                } else {
                    val size = f.length()
                    writeHeader(w, entry, size, seconds, '0')
                    var left = size
                    f.inputStream().use { input ->
                        while (left > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                            if (n < 0) break
                            w.write(buf, 0, n)
                            left -= n
                            t.tick(n.toLong())
                        }
                    }
                    // the file got shorter while it was packed: keep the archive valid
                    while (left > 0) {
                        val n = minOf(buf.size.toLong(), left).toInt()
                        w.write(ByteArray(n))
                        left -= n
                    }
                    val pad = ((BLOCK - size % BLOCK) % BLOCK).toInt()
                    if (pad > 0) w.write(ByteArray(pad))
                }
            }

            for (f in files) {
                t.label(f.name)
                add(f, f.name)
            }
            w.write(ByteArray(BLOCK * 2)) // the end marker
        }
    }

    private fun packed(out: File, packing: Packing): OutputStream {
        val raw = BufferedOutputStream(FileOutputStream(out), 64 * 1024)
        return when (packing) {
            Packing.NONE -> raw
            Packing.GZIP -> GZIPOutputStream(raw, 64 * 1024)
            Packing.BZIP2 -> org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(raw)
            Packing.XZ -> org.apache.commons.compress.compressors.xz.XZCompressorOutputStream(raw)
            Packing.LZ4 -> org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream(raw)
            Packing.ZSTD -> org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream(raw)
        }
    }

    /**
     * Writes [out] from [source]: the entries that [keep] accepts, with their links, modes and owners as they were,
     * then [added] (entry name to file; folder names end with "/"). Used by [ArchiveEdit].
     */
    fun rewrite(
        source: File,
        out: File,
        packing: Packing,
        keep: (String) -> Boolean,
        added: Map<String, File>,
        t: FileOps.Ticker
    ) {
        TarArchiveInputStream(open(source), "UTF-8").use { input ->
            TarArchiveOutputStream(packed(out, packing), "UTF-8").use { w ->
                w.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                w.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                w.setAddPaxHeadersForNonAsciiNames(true)
                val buf = ByteArray(64 * 1024)
                fun copy(from: InputStream) {
                    while (true) {
                        val n = from.read(buf)
                        if (n < 0) break
                        w.write(buf, 0, n)
                        t.tick(n.toLong())
                    }
                }
                while (true) {
                    val e = input.nextEntry ?: break
                    t.tick(0)
                    if (!keep(e.name.removePrefix("./").trimStart('/'))) continue
                    if (e.isSparse) throw IOException("${source.name} holds sparse files and cannot be rewritten")
                    w.putArchiveEntry(e)
                    copy(input)
                    w.closeArchiveEntry()
                }
                for ((name, file) in added) {
                    t.label(file.name)
                    t.tick(0)
                    val e = TarArchiveEntry(name)
                    e.setModTime(file.lastModified())
                    val folder = name.endsWith("/")
                    if (!folder) e.size = file.length()
                    w.putArchiveEntry(e)
                    if (!folder) file.inputStream().use { copy(it) }
                    w.closeArchiveEntry()
                }
            }
        }
    }

    private fun isAscii(s: String): Boolean = s.all { it.code in 32..126 }

    private fun writeHeader(w: OutputStream, fullName: String, size: Long, seconds: Long, type: Char) {
        val bytes = fullName.toByteArray(Charsets.UTF_8)
        var name = fullName
        var prefix = ""
        var pax = false

        if (!isAscii(fullName) || bytes.size > 100) {
            if (isAscii(fullName)) {
                // split at a "/" so that the folder part fits the prefix field (155) and the rest the name field (100)
                var at = fullName.lastIndexOf('/', fullName.length - 2)
                while (at > 0) {
                    if (at <= 155 && fullName.length - at - 1 <= 100) {
                        prefix = fullName.substring(0, at)
                        name = fullName.substring(at + 1)
                        break
                    }
                    at = fullName.lastIndexOf('/', at - 1)
                }
                if (prefix.isEmpty()) pax = true
            } else {
                pax = true
            }
        }

        if (pax) {
            val record = paxRecord("path", fullName)
            writeBlockHeader(w, "PaxHeader/entry", "", record.size.toLong(), 0L, 'x')
            w.write(record)
            val pad = ((BLOCK - record.size % BLOCK) % BLOCK)
            if (pad > 0) w.write(ByteArray(pad))
            // the plain header still gets a name that old programs can show
            name = fullName.map { if (it.code in 32..126) it else '_' }.joinToString("").takeLast(100)
        }
        writeBlockHeader(w, name, prefix, size, seconds, type)
    }

    /** "<length> path=<name>\n", where the length counts its own digits. */
    private fun paxRecord(key: String, value: String): ByteArray {
        val body = " $key=$value\n".toByteArray(Charsets.UTF_8)
        var digits = body.size.toString().length
        var total = body.size + digits
        if (total.toString().length != digits) {
            digits = total.toString().length
            total = body.size + digits
        }
        return total.toString().toByteArray(Charsets.US_ASCII) + body
    }

    private fun writeBlockHeader(w: OutputStream, name: String, prefix: String, size: Long, seconds: Long, type: Char) {
        val b = ByteArray(BLOCK)
        fun text(off: Int, len: Int, s: String) {
            val src = s.toByteArray(Charsets.UTF_8)
            System.arraycopy(src, 0, b, off, minOf(src.size, len))
        }

        fun octal(off: Int, len: Int, v: Long) {
            val s = java.lang.Long.toOctalString(v).padStart(len - 1, '0')
            text(off, len - 1, s.takeLast(len - 1))
        }

        text(0, 100, name)
        octal(100, 8, if (type == '5') 493L else 420L) // mode 0755 / 0644
        octal(108, 8, 0L)
        octal(116, 8, 0L)
        if (size > 8589934591L) { // too big for 11 octal digits: base-256
            b[124] = 0x80.toByte()
            var v = size
            for (i in 11 downTo 4) {
                b[124 + i] = (v and 0xff).toByte()
                v = v shr 8
            }
        } else {
            octal(124, 12, size)
        }
        octal(136, 12, maxOf(seconds, 0L))
        for (i in 148..155) b[i] = ' '.code.toByte()
        b[156] = type.code.toByte()
        text(257, 6, "ustar\u0000")
        text(263, 2, "00")
        if (prefix.isNotEmpty()) text(345, 155, prefix)

        var sum = 0L
        for (x in b) sum += (x.toInt() and 0xff)
        val chk = java.lang.Long.toOctalString(sum).padStart(6, '0')
        text(148, 6, chk)
        b[154] = 0
        b[155] = ' '.code.toByte()
        w.write(b)
    }
}
