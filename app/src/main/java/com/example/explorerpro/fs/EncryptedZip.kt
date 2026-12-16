// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The ZIP files that java.util.zip cannot read, with zip4j (Apache 2.0): password-protected ones (the old ZipCrypto and AES
 * are read, AES-256 is written) and split ones (name.z01, name.z02 ... name.zip).
 * The names inside a ZIP are never encrypted, so a protected ZIP can still be browsed; the password is asked for
 * when a file is opened or extracted.
 */
object EncryptedZip {

    /** The smallest piece zip4j writes. */
    const val MIN_SPLIT = 65_536L

    /** A name, kind and size inside a ZIP, for the listing. */
    class Listed(val name: String, val dir: Boolean, val size: Long)

    /** True when the files inside are encrypted. A file that is not a readable ZIP is simply "not encrypted". */
    fun isEncrypted(file: File): Boolean = try {
        ZipFile(file).isEncrypted
    } catch (e: Exception) {
        false
    }

    /**
     * True for the last piece (name.zip) of a split ZIP, the one that opens the whole set. Only the end of the file is read:
     * its "end of central directory" record says which disk (piece) it is, and the last piece of a split ZIP is not disk 0.
     * (Every listing of every ZIP asks this, so it must be cheap.)
     */
    fun isSplit(file: File): Boolean {
        try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val size = minOf(length, 65_557L).toInt() // the record is 22 bytes plus a comment of up to 65535
                if (size < 22) return false
                val buf = ByteArray(size)
                raf.seek(length - size)
                raf.readFully(buf)
                var i = size - 22
                while (i >= 0) {
                    if (buf[i] == 0x50.toByte() && buf[i + 1] == 0x4B.toByte() && buf[i + 2] == 0x05.toByte() && buf[i + 3] == 0x06.toByte()) {
                        val disk = (buf[i + 4].toInt() and 0xFF) or ((buf[i + 5].toInt() and 0xFF) shl 8)
                        return disk > 0
                    }
                    i--
                }
                return false
            }
        } catch (e: Exception) {
            return false
        }
    }

    /** True when java.util.zip cannot be used for this ZIP, so zip4j has to: it is in pieces, or encrypted. */
    fun needsZip4j(file: File): Boolean = isSplit(file) || isEncrypted(file)

    /** Opens the ZIP; an encrypted one needs its password to have been given (see [ArchivePasswords]). */
    private fun open(archive: File): ZipFile {
        val zip = ZipFile(archive)
        if (!zip.isEncrypted) return zip
        val password = ArchivePasswords.get(archive) ?: throw ArchivePasswordRequired(archive, false)
        zip.setPassword(password.toCharArray())
        return zip
    }

    /** Everything in the ZIP, for the listing (the names of an encrypted ZIP are not encrypted). */
    fun list(archive: File): List<Listed> =
        ZipFile(archive).fileHeaders.map { Listed(it.fileName, it.isDirectory, it.uncompressedSize) }

    /** Same rules as [Archives.extract]: [wanted] picks the entries, [rel] gives their path inside [dstDir]. */
    fun extract(archive: File, wanted: (String) -> Boolean, rel: (String) -> String, dstDir: File, t: FileOps.Ticker) {
        val zip = open(archive)
        val encrypted = zip.isEncrypted
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        for (h in zip.fileHeaders) {
            val name = h.fileName
            if (!wanted(name)) continue
            val path = rel(name)
            if (path.isEmpty()) continue
            t.label(path)
            val target = File(dstDir, path)
            val canonical = target.canonicalPath
            // Zip-slip protection, the same rule every other format uses.
            if (canonical != root && !canonical.startsWith(root + File.separator)) {
                throw SecurityException("Blocked unsafe path: $name")
            }
            if (h.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                try {
                    zip.getInputStream(h).use { input ->
                        target.outputStream().use { out -> FileOps.pump(input, out, t) }
                    }
                } catch (e: ZipException) {
                    target.delete() // no half-written file
                    if (encrypted) throw ArchivePasswords.wrong(archive, e)
                    throw e
                }
            }
        }
    }

    /** Writes one file of the archive to [out]. */
    fun readTo(archive: File, inner: String, out: File) {
        val zip = open(archive)
        val encrypted = zip.isEncrypted
        val header = zip.getFileHeader(inner) ?: throw IOException("Not found: $inner")
        try {
            zip.getInputStream(header).use { input ->
                out.outputStream().use { o -> FileOps.pump(input, o, FileOps.NoTicker) }
            }
        } catch (e: ZipException) {
            out.delete()
            if (encrypted) throw ArchivePasswords.wrong(archive, e)
            throw e
        }
    }

    /** The piece files of a split ZIP: name.z01, name.z02 ... next to name.zip. */
    fun pieces(zip: File): List<File> {
        val base = zip.nameWithoutExtension
        val found = zip.parentFile?.listFiles { f ->
            val rest = f.name.removePrefix(base).lowercase()
            f.isFile && f.name.startsWith(base) && rest.startsWith(".z") && rest.length > 2 && rest.drop(2).all { it.isDigit() }
        }
        return found?.sortedBy { it.name } ?: emptyList()
    }

    /**
     * A ZIP in pieces of [pieceBytes] each (at least [MIN_SPLIT]): name.z01, name.z02 ... and name.zip last. For one folder, or
     * for files; a mix of folders and files in one go is not offered by zip4j's split writer. A failure removes every piece.
     */
    fun createSplit(files: List<File>, out: File, pieceBytes: Long) {
        if (pieceBytes < MIN_SPLIT) throw IOException("A piece must be at least ${MIN_SPLIT / 1024} KB")
        val folder = files.singleOrNull()?.takeIf { it.isDirectory }
        if (folder == null && files.any { it.isDirectory }) throw IOException("Choose one folder, or only files, to split")
        val params = ZipParameters().apply { compressionMethod = CompressionMethod.DEFLATE }
        try {
            val zip = ZipFile(out)
            if (folder != null) zip.createSplitZipFileFromFolder(folder, params, true, pieceBytes)
            else zip.createSplitZipFile(files, params, true, pieceBytes)
        } catch (e: Exception) {
            pieces(out).forEach { it.delete() }
            out.delete()
            throw e
        }
    }

    /** A new ZIP with every file encrypted (AES-256). Folders are kept, links are skipped, like [FileOps.zip]. */
    fun create(files: List<File>, out: File, password: CharArray, t: FileOps.Ticker) {
        val outPath = out.canonicalPath
        val fileParams = ZipParameters().apply {
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            compressionMethod = CompressionMethod.DEFLATE
        }
        ZipOutputStream(out.outputStream().buffered(), password).use { zos ->
            fun add(f: File, entry: String) {
                if (FileOps.isSymlink(f) || f.canonicalPath == outPath) return
                t.tick(0)
                if (f.isDirectory) {
                    val dir = ZipParameters().apply {
                        fileNameInZip = "$entry/"
                        isEncryptFiles = false
                        compressionMethod = CompressionMethod.STORE
                    }
                    zos.putNextEntry(dir)
                    zos.closeEntry()
                    f.listFiles()?.forEach { add(it, "$entry/${it.name}") }
                } else {
                    val p = ZipParameters(fileParams).apply {
                        fileNameInZip = entry
                        lastModifiedFileTime = f.lastModified()
                    }
                    zos.putNextEntry(p)
                    f.inputStream().use { FileOps.pump(it, zos, t) }
                    zos.closeEntry()
                }
            }
            files.forEach {
                t.label(it.name)
                add(it, it.name)
            }
        }
    }
}
