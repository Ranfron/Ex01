package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ContentSniffTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun pad(b: ByteArray, size: Int = 64) = b.copyOf(maxOf(size, b.size))

    private fun file(name: String, data: ByteArray): File = File(folder.root, name).also { it.writeBytes(data) }

    private fun fixture(name: String): File {
        val input = javaClass.classLoader!!.getResourceAsStream("docs/$name") ?: error("missing fixture $name")
        return File(folder.root, "noextension_$name").also { f -> input.use { i -> f.outputStream().use { i.copyTo(it) } } }
    }

    private fun label(b: ByteArray) = ContentSniff.detect(pad(b))?.label

    @Test
    fun picturesAreRecognisedBySignature() {
        assertEquals("JPEG", label(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10, 'J'.code, 'F'.code, 'I'.code, 'F'.code)))
        assertEquals("PNG", label(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals("GIF", label("GIF89a".toByteArray()))
        assertEquals("WebP", label("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("TIFF", label(bytes(0x49, 0x49, 0x2A, 0x00)))
        assertEquals("TIFF", label(bytes(0x4D, 0x4D, 0x00, 0x2A)))
        assertEquals("ICO", label(bytes(0, 0, 1, 0, 3, 0)))
    }

    @Test
    fun aBmpNeedsARealHeaderNotJustTheLettersBM() {
        val real = ByteArray(64).also { it[0] = 'B'.code.toByte(); it[1] = 'M'.code.toByte(); it[14] = 40 }
        assertEquals("BMP", ContentSniff.detect(real)?.label)
        assertNull(ContentSniff.detect(pad("BM is the start of this ordinary text file".toByteArray())))
    }

    @Test
    fun documentsVideoAndAudio() {
        assertEquals("PDF", label("%PDF-1.7\n".toByteArray()))
        assertEquals("RTF", label("{\\rtf1\\ansi".toByteArray()))
        assertEquals("MP3", label("ID3\u0004\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("MP3", label(bytes(0xFF, 0xFB, 0x90, 0x00))) // an MPEG frame without a tag
        assertEquals("FLAC", label("fLaC".toByteArray()))
        assertEquals("Ogg", label("OggS\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("WAV", label("RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("AVI", label("RIFF\u0000\u0000\u0000\u0000AVI LIST".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("MIDI", label("MThd".toByteArray()))
        assertEquals("AMR", label("#!AMR\n".toByteArray()))
    }

    @Test
    fun theFtypBrandTellsMp4FromMovM4aAnd3gpAndHeic() {
        fun ftyp(brand: String) = bytes(0, 0, 0, 0x18) + "ftyp$brand".toByteArray() + ByteArray(20)
        assertEquals("MP4", label(ftyp("isom")))
        assertEquals("MP4", label(ftyp("mp42")))
        assertEquals("QuickTime", label(ftyp("qt  ")))
        assertEquals("M4A", label(ftyp("M4A ")))
        assertEquals("3GP", label(ftyp("3gp4")))
        assertEquals("HEIC", label(ftyp("heic")))
        assertEquals("AVIF", label(ftyp("avif")))
        assertEquals(Kind.AUDIO, ContentSniff.detect(pad(ftyp("M4A ")))!!.kind)
        assertEquals(Kind.VIDEO, ContentSniff.detect(pad(ftyp("isom")))!!.kind)
    }

    @Test
    fun matroskaAndWebmShareASignatureButNotTheDocType() {
        assertEquals("WebM", label(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x93, 0x42, 0x82, 0x84) + "webm".toByteArray()))
        assertEquals("Matroska", label(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x93, 0x42, 0x82, 0x88) + "matroska".toByteArray()))
    }

    @Test
    fun archivesAndPrograms() {
        assertEquals("7-Zip", label(bytes(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C, 0, 4)))
        assertEquals("RAR", label("Rar!\u001A\u0007\u0001\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("GZIP", label(bytes(0x1F, 0x8B, 8, 0)))
        assertEquals("BZip2", label("BZh91AY".toByteArray()))
        assertEquals("XZ", label(bytes(0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00)))
        assertEquals("SQLite", label("SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("ELF", label(bytes(0x7F, 0x45, 0x4C, 0x46, 2, 1)))
        assertEquals("EXE", label("MZ".toByteArray() + ByteArray(100)))
        assertEquals("DEX", label("dex\n035\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("Java class", label(bytes(0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 0x34)))
        assertEquals("WebAssembly", label(bytes(0x00, 0x61, 0x73, 0x6D, 1, 0, 0, 0)))
        assertEquals("Office 97-2003", label(bytes(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)))
    }

    @Test
    fun aTarFileHasUstarAtByte257() {
        val header = ByteArray(512)
        "ustar".toByteArray().copyInto(header, 257)
        assertEquals("TAR", ContentSniff.detect(header)?.label)
    }

    @Test
    fun plainTextXmlAndHtmlHaveNoSignatureAndAreNotGuessed() {
        assertNull(ContentSniff.detect(pad("just some words in a text file".toByteArray())))
        assertNull(ContentSniff.detect(pad("<?xml version=\"1.0\"?><a/>".toByteArray())))
        assertNull(ContentSniff.detect(pad("<!DOCTYPE html><html></html>".toByteArray())))
        assertNull(ContentSniff.detect(pad("{\"json\": true}".toByteArray())))
        assertNull(ContentSniff.detect(ByteArray(2)))
        assertNull(ContentSniff.detect(ByteArray(0)))
    }

    @Test
    fun aFileIsReadAndAZipIsLookedInto() {
        val gz = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write("hello".toByteArray()) } }.toByteArray()
        assertEquals("GZIP", ContentSniff.detect(file("download", gz))?.label)
        assertNull(ContentSniff.detect(file("notes", "plain text".toByteArray())))
        assertNull(ContentSniff.detect(File(folder.root, "missing")))
        assertNull(ContentSniff.detect(file("empty", ByteArray(0))))
    }

    @Test
    fun officeFilesAndEpubAreToldApartInsideTheZip() {
        assertEquals("DOCX", ContentSniff.detect(fixture("sample.docx"))?.label)
        assertEquals("XLSX", ContentSniff.detect(fixture("sample.xlsx"))?.label)
        assertEquals("PPTX", ContentSniff.detect(fixture("sample.pptx"))?.label)
        assertEquals("ODT", ContentSniff.detect(fixture("sample.odt"))?.label)
        assertEquals("ODS", ContentSniff.detect(fixture("sample.ods"))?.label)
        assertEquals("EPUB", ContentSniff.detect(fixture("sample.epub"))?.label)
        assertEquals(Kind.DOC, ContentSniff.detect(fixture("sample.docx"))!!.kind)
    }

    private fun zipOf(name: String, vararg parts: String): File {
        val f = File(folder.root, name)
        ZipOutputStream(f.outputStream()).use { z -> for (p in parts) { z.putNextEntry(ZipEntry(p)); z.write(1); z.closeEntry() } }
        return f
    }

    @Test
    fun anApkAJarAndAPlainZip() {
        val apk = ContentSniff.detect(zipOf("a", "AndroidManifest.xml", "classes.dex", "res/x.png"))!!
        assertEquals("APK", apk.label)
        assertEquals(Kind.APK, apk.kind)
        assertEquals("JAR", ContentSniff.detect(zipOf("b", "META-INF/MANIFEST.MF", "a/B.class"))?.label)
        val plain = ContentSniff.detect(zipOf("c", "readme.txt", "photos/1.jpg"))!!
        assertEquals("ZIP", plain.label)
        assertEquals("zip", plain.exts.first())
    }

    @Test
    fun aBrokenZipIsStillCalledZip() {
        val broken = file("broken", bytes(0x50, 0x4B, 0x03, 0x04) + ByteArray(30) { 7 })
        assertEquals("ZIP", ContentSniff.detect(broken)?.label)
    }

    @Test
    fun theNormalExtensionOfEachFormatIsKnownSoMatchingNamesAreNotReported() {
        val jpeg = ContentSniff.detect(pad(bytes(0xFF, 0xD8, 0xFF, 0xE0)))!!
        assertTrue("jpg" in jpeg.exts && "jpeg" in jpeg.exts)
        assertEquals("jpg", jpeg.exts.first())
        assertEquals("image/jpeg", jpeg.mime)
        val zip = ContentSniff.detect(pad(bytes(0x50, 0x4B, 0x03, 0x04)))!!
        assertTrue("docx" in zip.exts && "cbz" in zip.exts)
        assertFalse("png" in zip.exts)
        assertNotNull(ContentSniff.detect(pad(bytes(0x1F, 0x8B, 8, 0)))?.exts?.contains("tgz"))
    }
}
