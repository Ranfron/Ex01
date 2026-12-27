// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.archive

import java.io.File
import java.io.RandomAccessFile

/**
 * Where the bytes of a stored (uncompressed) entry sit inside the archive file, so they can be read with a seek and no
 * extraction. The Java ZIP API does not give these offsets, so the central directory (ZIP) and the 512-byte headers (TAR)
 * are read here. Anything unusual (ZIP64, encryption, compression, a bad header) gives no offsets, and the caller then
 * uses the extracted copy instead.
 */
object ArchiveOffsets {

    class Slot(val dataOffset: Long, val size: Long)

    /** Stored entries of a plain ZIP, by name. Null when the file is not a ZIP this code reads. */
    fun zipSlots(file: File): Map<String, Slot>? {
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            if (length < 22) return null
            val searchFrom = maxOf(0L, length - 22 - 65535)
            val tail = ByteArray((length - searchFrom).toInt())
            raf.seek(searchFrom)
            raf.readFully(tail)
            var eocd = -1
            for (i in tail.size - 22 downTo 0) {
                if (u32(tail, i) == 0x06054b50L) {
                    eocd = i
                    break
                }
            }
            if (eocd < 0) return null
            val count = u16(tail, eocd + 10)
            val centralSize = u32(tail, eocd + 12)
            val centralOffset = u32(tail, eocd + 16)
            if (count == 0xFFFF || centralSize == 0xFFFFFFFFL || centralOffset == 0xFFFFFFFFL) return null

            val central = ByteArray(centralSize.toInt())
            raf.seek(centralOffset)
            raf.readFully(central)
            val slots = LinkedHashMap<String, Slot>()
            var p = 0
            for (n in 0 until count) {
                if (p + 46 > central.size || u32(central, p) != 0x02014b50L) return null
                val flags = u16(central, p + 8)
                val method = u16(central, p + 10)
                val compressed = u32(central, p + 20)
                val uncompressed = u32(central, p + 24)
                val nameLen = u16(central, p + 28)
                val extraLen = u16(central, p + 30)
                val commentLen = u16(central, p + 32)
                val localOffset = u32(central, p + 42)
                if (p + 46 + nameLen > central.size) return null
                val name = String(central, p + 46, nameLen, Charsets.UTF_8)
                p += 46 + nameLen + extraLen + commentLen
                if (method != 0 || (flags and 1) != 0 || compressed != uncompressed) continue
                val local = ByteArray(30)
                raf.seek(localOffset)
                raf.readFully(local)
                if (u32(local, 0) != 0x04034b50L) return null
                // the local header has its own name and extra lengths, which decide where the bytes start
                val dataOffset = localOffset + 30 + u16(local, 26) + u16(local, 28)
                slots[clean(name)] = Slot(dataOffset, compressed)
            }
            return slots
        }
    }

    /** Stored entries of a plain, uncompressed TAR, by name. Null for anything else. */
    fun tarSlots(file: File): Map<String, Slot>? {
        if (!file.extension.equals("tar", ignoreCase = true)) return null
        RandomAccessFile(file, "r").use { raf ->
            val slots = LinkedHashMap<String, Slot>()
            val header = ByteArray(512)
            var pos = 0L
            var longName: String? = null
            var paxPath: String? = null
            var paxSize: Long? = null
            while (pos + 512 <= raf.length()) {
                raf.seek(pos)
                raf.readFully(header)
                if (header.all { it == 0.toByte() }) break
                if ((header[124].toInt() and 0x80) != 0) return null // base-256 sizes: not read here
                val recordSize = octal(header, 124, 12) ?: return null
                val type = header[156].toInt().toChar()
                val dataStart = pos + 512
                when (type) {
                    'L' -> longName = readText(raf, dataStart, recordSize)
                    'x' -> {
                        val pax = parsePax(readText(raf, dataStart, recordSize))
                        paxPath = pax["path"]
                        paxSize = pax["size"]?.toLongOrNull()
                    }
                    '0', '\u0000', '7' -> {
                        val nameField = cString(header, 0, 100)
                        val magic = String(header, 257, 5, Charsets.ISO_8859_1)
                        val prefix = if (magic == "ustar") cString(header, 345, 155) else ""
                        val name = paxPath ?: longName ?: if (prefix.isNotEmpty()) "$prefix/$nameField" else nameField
                        slots[clean(name)] = Slot(dataStart, paxSize ?: recordSize)
                        longName = null
                        paxPath = null
                        paxSize = null
                    }
                    else -> {
                        longName = null
                        paxPath = null
                        paxSize = null
                    }
                }
                pos = dataStart + ((recordSize + 511) / 512) * 512
            }
            return slots
        }
    }

    fun clean(name: String): String = name.trimEnd('/').removePrefix("./")

    private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)

    private fun u32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xff) or ((b[o + 1].toLong() and 0xff) shl 8) or
            ((b[o + 2].toLong() and 0xff) shl 16) or ((b[o + 3].toLong() and 0xff) shl 24)

    private fun octal(b: ByteArray, off: Int, len: Int): Long? {
        val text = String(b, off, len, Charsets.ISO_8859_1).trim { it == ' ' || it == '\u0000' }
        if (text.isEmpty()) return 0L
        return text.toLongOrNull(8)
    }

    private fun cString(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun readText(raf: RandomAccessFile, at: Long, size: Long): String {
        val n = minOf(size, 1024L * 1024L).toInt()
        val bytes = ByteArray(n)
        raf.seek(at)
        raf.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    /** "<length> key=value\n" records of a PAX header. */
    private fun parsePax(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (i < text.length) {
            val space = text.indexOf(' ', i)
            if (space < 0) break
            val len = text.substring(i, space).toIntOrNull() ?: break
            val record = text.substring(space + 1, minOf(text.length, i + len)).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) out[record.substring(0, eq)] = record.substring(eq + 1)
            if (len <= 0) break
            i += len
        }
        return out
    }
}
