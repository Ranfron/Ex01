// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

/** What a file turned out to be when its first bytes were looked at, whatever its name says. */
class Sniffed(
    /** The format's own name ("JPEG", "PDF", "7-Zip"...). Names of formats are the same in every language. */
    val label: String,
    val kind: Kind,
    val mime: String,
    /** Every extension that is normal for this format; the first is the usual one. */
    val exts: Set<String>
)

/**
 * Tells what a file is by what is inside it: a picture saved without an extension, a ".bin" that is really a ZIP, a
 * download called "file (1)". Only formats with a clear signature are reported; plain text, XML and HTML have none,
 * so they are never guessed here.
 */
object ContentSniff {

    private fun s(label: String, kind: Kind, mime: String, vararg exts: String) = Sniffed(label, kind, mime, linkedSetOf(*exts))

    private val jpeg = s("JPEG", Kind.IMAGE, "image/jpeg", "jpg", "jpeg", "jpe", "jfif")
    private val png = s("PNG", Kind.IMAGE, "image/png", "png")
    private val gif = s("GIF", Kind.IMAGE, "image/gif", "gif")
    private val webp = s("WebP", Kind.IMAGE, "image/webp", "webp")
    private val bmp = s("BMP", Kind.IMAGE, "image/bmp", "bmp", "dib")
    private val tiff = s("TIFF", Kind.IMAGE, "image/tiff", "tif", "tiff")
    private val ico = s("ICO", Kind.IMAGE, "image/vnd.microsoft.icon", "ico", "cur")
    private val pdf = s("PDF", Kind.PDF, "application/pdf", "pdf")
    private val zip = s(
        "ZIP", Kind.ARCHIVE, "application/zip", "zip", "jar", "war", "aar", "apks", "xapk", "apkm", "cbz", "kmz", "whl", "xpi", "crx",
        "3mf", "docx", "xlsx", "pptx", "odt", "ods", "odp", "odg", "epub", "apk"
    )
    private val sevenZ = s("7-Zip", Kind.ARCHIVE, "application/x-7z-compressed", "7z")
    private val rar = s("RAR", Kind.ARCHIVE, "application/vnd.rar", "rar", "cbr")
    private val gzip = s("GZIP", Kind.ARCHIVE, "application/gzip", "gz", "tgz", "svgz")
    private val bzip2 = s("BZip2", Kind.ARCHIVE, "application/x-bzip2", "bz2", "tbz2", "tbz")
    private val xz = s("XZ", Kind.ARCHIVE, "application/x-xz", "xz", "txz")
    private val lz4 = s("LZ4", Kind.ARCHIVE, "application/x-lz4", "lz4", "tlz4")
    private val zstd = s("Zstandard", Kind.ARCHIVE, "application/zstd", "zst", "tzst")
    private val tar = s("TAR", Kind.ARCHIVE, "application/x-tar", "tar")
    private val apk = s("APK", Kind.APK, "application/vnd.android.package-archive", "apk")
    private val docx = s("DOCX", Kind.DOC, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx", "docm")
    private val xlsx = s("XLSX", Kind.DOC, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx", "xlsm")
    private val pptx = s("PPTX", Kind.DOC, "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx", "pptm")
    private val odt = s("ODT", Kind.DOC, "application/vnd.oasis.opendocument.text", "odt")
    private val ods = s("ODS", Kind.DOC, "application/vnd.oasis.opendocument.spreadsheet", "ods")
    private val odp = s("ODP", Kind.DOC, "application/vnd.oasis.opendocument.presentation", "odp")
    private val epub = s("EPUB", Kind.DOC, "application/epub+zip", "epub")
    private val jar = s("JAR", Kind.ARCHIVE, "application/java-archive", "jar", "war", "aar")
    private val ole = s("Office 97-2003", Kind.DOC, "application/x-ole-storage", "doc", "xls", "ppt", "msg", "msi", "vsd", "pub", "dot", "xlt", "pps")
    private val rtf = s("RTF", Kind.DOC, "application/rtf", "rtf")
    private val mp4 = s("MP4", Kind.VIDEO, "video/mp4", "mp4", "m4v", "f4v", "mov", "3gp", "3g2")
    private val quickTime = s("QuickTime", Kind.VIDEO, "video/quicktime", "mov", "qt")
    private val threeGp = s("3GP", Kind.VIDEO, "video/3gpp", "3gp", "3g2", "mp4")
    private val m4a = s("M4A", Kind.AUDIO, "audio/mp4", "m4a", "m4b", "m4r", "mp4")
    private val heic = s("HEIC", Kind.IMAGE, "image/heic", "heic", "heif", "heics", "hif")
    private val avif = s("AVIF", Kind.IMAGE, "image/avif", "avif")
    private val matroska = s("Matroska", Kind.VIDEO, "video/x-matroska", "mkv", "mk3d", "mka")
    private val webm = s("WebM", Kind.VIDEO, "video/webm", "webm")
    private val avi = s("AVI", Kind.VIDEO, "video/x-msvideo", "avi")
    private val wav = s("WAV", Kind.AUDIO, "audio/wav", "wav", "wave")
    private val mp3 = s("MP3", Kind.AUDIO, "audio/mpeg", "mp3", "mp2", "mpga")
    private val ogg = s("Ogg", Kind.AUDIO, "audio/ogg", "ogg", "oga", "ogv", "opus", "spx")
    private val flac = s("FLAC", Kind.AUDIO, "audio/flac", "flac")
    private val amr = s("AMR", Kind.AUDIO, "audio/amr", "amr")
    private val midi = s("MIDI", Kind.AUDIO, "audio/midi", "mid", "midi", "kar")
    private val sqlite = s("SQLite", Kind.OTHER, "application/x-sqlite3", "db", "sqlite", "sqlite3", "db3", "sdb", "s3db")
    private val elf = s("ELF", Kind.OTHER, "application/x-elf", "so", "elf", "bin", "o", "out")
    private val exe = s("EXE", Kind.OTHER, "application/vnd.microsoft.portable-executable", "exe", "dll", "sys", "scr", "ocx", "com")
    private val dex = s("DEX", Kind.OTHER, "application/octet-stream", "dex")
    private val javaClass = s("Java class", Kind.OTHER, "application/java-vm", "class")
    private val wasm = s("WebAssembly", Kind.OTHER, "application/wasm", "wasm")
    private val psd = s("PSD", Kind.OTHER, "image/vnd.adobe.photoshop", "psd")

    private fun starts(h: ByteArray, n: Int, vararg sig: Int): Boolean {
        if (n < sig.size) return false
        for (i in sig.indices) if ((h[i].toInt() and 0xff) != sig[i]) return false
        return true
    }

    private fun ascii(h: ByteArray, n: Int, at: Int, text: String): Boolean {
        if (n < at + text.length) return false
        for (i in text.indices) if (h[at + i].toInt() != text[i].code) return false
        return true
    }

    /**
     * What the first bytes say, or null. [n] is how many bytes of [head] are real. A ZIP file is only reported as "ZIP" here
     * (telling Word from Excel from an APK takes a look inside); [detect] on a file does that.
     */
    fun detect(head: ByteArray, n: Int = head.size): Sniffed? {
        if (n < 4) return null
        return when {
            starts(head, n, 0xFF, 0xD8, 0xFF) -> jpeg
            starts(head, n, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> png
            ascii(head, n, 0, "GIF87a") || ascii(head, n, 0, "GIF89a") -> gif
            ascii(head, n, 0, "RIFF") && ascii(head, n, 8, "WEBP") -> webp
            ascii(head, n, 0, "RIFF") && ascii(head, n, 8, "WAVE") -> wav
            ascii(head, n, 0, "RIFF") && ascii(head, n, 8, "AVI ") -> avi
            ascii(head, n, 0, "BM") && isBmpHeader(head, n) -> bmp
            starts(head, n, 0x49, 0x49, 0x2A, 0x00) || starts(head, n, 0x4D, 0x4D, 0x00, 0x2A) -> tiff
            starts(head, n, 0x00, 0x00, 0x01, 0x00) && n >= 6 && (head[4].toInt() and 0xff) in 1..255 -> ico
            ascii(head, n, 0, "8BPS") -> psd
            ascii(head, n, 0, "%PDF-") -> pdf
            starts(head, n, 0x50, 0x4B, 0x03, 0x04) || starts(head, n, 0x50, 0x4B, 0x05, 0x06) -> zip
            starts(head, n, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> sevenZ
            ascii(head, n, 0, "Rar!\u001A\u0007") -> rar
            starts(head, n, 0x1F, 0x8B) -> gzip
            ascii(head, n, 0, "BZh") && n >= 4 && head[3].toInt() in '1'.code..'9'.code -> bzip2
            starts(head, n, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00) -> xz
            starts(head, n, 0x04, 0x22, 0x4D, 0x18) -> lz4
            starts(head, n, 0x28, 0xB5, 0x2F, 0xFD) -> zstd
            ascii(head, n, 257, "ustar") -> tar
            ascii(head, n, 4, "ftyp") -> isoBase(head, n)
            starts(head, n, 0x1A, 0x45, 0xDF, 0xA3) -> if (containsAscii(head, n, "webm")) webm else matroska
            ascii(head, n, 0, "OggS") -> ogg
            ascii(head, n, 0, "fLaC") -> flac
            ascii(head, n, 0, "#!AMR") -> amr
            ascii(head, n, 0, "MThd") -> midi
            ascii(head, n, 0, "ID3") || isMpegFrame(head, n) -> mp3
            ascii(head, n, 0, "SQLite format 3") -> sqlite
            starts(head, n, 0x7F, 0x45, 0x4C, 0x46) -> elf
            starts(head, n, 0xCA, 0xFE, 0xBA, 0xBE) -> javaClass
            ascii(head, n, 0, "dex\n") -> dex
            starts(head, n, 0x00, 0x61, 0x73, 0x6D) -> wasm
            starts(head, n, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) -> ole
            ascii(head, n, 0, "{\\rtf") -> rtf
            ascii(head, n, 0, "MZ") && n >= 64 -> exe
            else -> null
        }
    }

    /** A real BMP has a known size for its info header at byte 14 (so a text file that starts with "BM" is not taken for one). */
    private fun isBmpHeader(h: ByteArray, n: Int): Boolean {
        if (n < 18) return false
        val size = (h[14].toInt() and 0xff) or ((h[15].toInt() and 0xff) shl 8) or ((h[16].toInt() and 0xff) shl 16) or ((h[17].toInt() and 0xff) shl 24)
        return size in setOf(12, 40, 52, 56, 64, 108, 124)
    }

    /** MPEG audio without a tag starts with 11 set bits, then a valid version and layer. */
    private fun isMpegFrame(h: ByteArray, n: Int): Boolean {
        if (n < 4) return false
        val b0 = h[0].toInt() and 0xff
        val b1 = h[1].toInt() and 0xff
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return false
        val version = (b1 shr 3) and 3 // 1 is reserved
        val layer = (b1 shr 1) and 3 // 0 is reserved
        val bitrate = (h[2].toInt() and 0xff) shr 4 // 15 is invalid
        return version != 1 && layer != 0 && bitrate != 15 && bitrate != 0
    }

    private fun containsAscii(h: ByteArray, n: Int, text: String): Boolean {
        for (i in 0..(n - text.length)) if (ascii(h, n, i, text)) return true
        return false
    }

    /** MP4, MOV, 3GP, M4A, HEIC and AVIF all start with an "ftyp" box that names the kind in its brand. */
    private fun isoBase(h: ByteArray, n: Int): Sniffed {
        if (n < 12) return mp4
        val brand = String(h, 8, 4, Charsets.ISO_8859_1)
        return when {
            brand.startsWith("M4A") || brand.startsWith("M4B") || brand.startsWith("M4P") -> m4a
            brand == "qt  " -> quickTime
            brand.startsWith("3g") -> threeGp
            brand == "heic" || brand == "heix" || brand == "heim" || brand == "heis" || brand == "hevc" || brand == "mif1" || brand == "msf1" -> heic
            brand == "avif" || brand == "avis" -> avif
            else -> mp4
        }
    }

    /** A file's type by its content, or null when it has no clear signature (plain text, for instance). */
    fun detect(file: File): Sniffed? {
        val head = ByteArray(300)
        val n = try {
            FileInputStream(file).use { it.read(head) }
        } catch (_: Exception) {
            return null
        }
        if (n <= 0) return null
        val found = detect(head, n) ?: return null
        return if (found === zip) zipKind(file) else found
    }

    /** Looks at the names inside a ZIP to tell Word, Excel, an APK, a JAR... from a plain archive. */
    private fun zipKind(file: File): Sniffed {
        return try {
            ZipFile(file).use { z ->
                val names = HashSet<String>()
                val all = z.entries()
                while (all.hasMoreElements() && names.size < 5000) names.add(all.nextElement().name)
                when {
                    "AndroidManifest.xml" in names && ("classes.dex" in names || "resources.arsc" in names) -> apk
                    "mimetype" in names -> {
                        val type = z.getInputStream(z.getEntry("mimetype")).use {
                            val buf = ByteArray(100) // (readNBytes would need Android 13)
                            String(buf, 0, maxOf(0, it.read(buf)), Charsets.US_ASCII).trim()
                        }
                        when {
                            type == "application/epub+zip" -> epub
                            type == "application/vnd.oasis.opendocument.text" -> odt
                            type == "application/vnd.oasis.opendocument.spreadsheet" -> ods
                            type == "application/vnd.oasis.opendocument.presentation" -> odp
                            else -> zip
                        }
                    }
                    "[Content_Types].xml" in names && names.any { it.startsWith("word/") } -> docx
                    "[Content_Types].xml" in names && names.any { it.startsWith("xl/") } -> xlsx
                    "[Content_Types].xml" in names && names.any { it.startsWith("ppt/") } -> pptx
                    "META-INF/MANIFEST.MF" in names -> jar
                    else -> zip
                }
            }
        } catch (_: Exception) {
            zip
        }
    }
}
