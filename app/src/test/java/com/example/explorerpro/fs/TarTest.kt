package com.example.explorerpro.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

class TarTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker

    private fun tree(): File {
        val src = folder.newFolder("src")
        val longDir = "d".repeat(60) + "/" + "e".repeat(60) + "/" + "f".repeat(60) // too long for the name field, fits prefix + name
        File(src, "a.txt").writeText("hello\n")
        File(src, "dir/sub/emptydir").mkdirs()
        File(src, "dir/b.txt").writeText("bee")
        File(src, "empty.bin").writeBytes(ByteArray(0))
        File(src, "dir/ünï 名前.txt").writeText("unicode name")
        File(src, "$longDir/deep.txt").also { it.parentFile.mkdirs() }.writeText("deep")
        File(src, "x".repeat(150) + ".txt").writeText("a single name longer than 100 bytes") // needs a PAX header
        File(src, "big.bin").writeBytes(ByteArray(300_000) { (it * 31 + 7).toByte() })
        File(src, "exact512.bin").writeBytes(ByteArray(512) { 5 })
        return src
    }

    private fun sameTree(a: File, b: File) {
        val left = a.walkTopDown().filter { it != a }.map { it.relativeTo(a).path }.sorted().toList()
        val right = b.walkTopDown().filter { it != b }.map { it.relativeTo(b).path }.sorted().toList()
        assertEquals(left, right)
        for (rel in left) {
            val x = File(a, rel)
            val y = File(b, rel)
            assertEquals(rel, x.isDirectory, y.isDirectory)
            if (x.isFile) assertArrayEquals(rel, x.readBytes(), y.readBytes())
        }
    }

    @Test
    fun aTarGzRoundTripKeepsEverything() {
        val src = tree()
        val out = File(folder.root, "t.tar.gz")
        Tar.create(src.listFiles()!!.toList(), out, true, quiet)
        val dst = folder.newFolder("dst")
        Tar.extract(out, { true }, { it }, dst, quiet)
        sameTree(src, dst)
    }

    @Test
    fun aPlainTarRoundTripKeepsEverything() {
        val src = tree()
        val out = File(folder.root, "t.tar")
        Tar.create(src.listFiles()!!.toList(), out, false, quiet)
        val dst = folder.newFolder("dst")
        Tar.extract(out, { true }, { it }, dst, quiet)
        sameTree(src, dst)
    }

    @Test
    fun theIndexListsFoldersFilesSizesAndLongNames() {
        val src = tree()
        val out = File(folder.root, "t.tar.gz")
        Tar.create(src.listFiles()!!.toList(), out, true, quiet)
        val items = Tar.index(out).associateBy { it.name }
        assertTrue(items["dir/"]!!.dir)
        assertTrue(items["dir/sub/emptydir/"]!!.dir)
        assertEquals(300_000L, items["big.bin"]!!.size)
        assertEquals(0L, items["empty.bin"]!!.size)
        assertTrue(items.containsKey("x".repeat(150) + ".txt"))
        assertTrue(items.containsKey("dir/ünï 名前.txt"))
        assertTrue(items.keys.any { it.endsWith("/deep.txt") && it.length > 150 })
    }

    @Test
    fun onlyTheChosenEntriesAreUnpackedAndTheBaseFolderIsStripped() {
        val src = tree()
        val out = File(folder.root, "t.tar")
        Tar.create(src.listFiles()!!.toList(), out, false, quiet)
        val dst = folder.newFolder("part")
        Tar.extract(out, { it == "dir/b.txt" }, { it.removePrefix("dir/") }, dst, quiet)
        assertEquals("bee", File(dst, "b.txt").readText())
        assertEquals(1, dst.listFiles()!!.size)
    }

    @Test
    fun oneEntryCanBeCopiedOut() {
        val src = tree()
        val out = File(folder.root, "t.tar.gz")
        Tar.create(src.listFiles()!!.toList(), out, true, quiet)
        val one = File(folder.root, "one.bin")
        Tar.readTo(out, "big.bin", one)
        assertArrayEquals(File(src, "big.bin").readBytes(), one.readBytes())
    }

    /** A 512-byte ustar header, written by hand, so the test can make an archive the app itself would never create. */
    private fun header(name: String, size: Int): ByteArray {
        val b = ByteArray(512)
        fun put(off: Int, text: String) = text.toByteArray().copyInto(b, off)
        put(0, name)
        put(100, "0000644\u0000")
        put(124, size.toString(8).padStart(11, '0') + "\u0000")
        put(136, "00000000000\u0000")
        for (i in 148..155) b[i] = ' '.code.toByte()
        b[156] = '0'.code.toByte()
        put(257, "ustar\u0000")
        put(263, "00")
        var sum = 0
        for (x in b) sum += x.toInt() and 0xff
        put(148, sum.toString(8).padStart(6, '0') + "\u0000 ")
        return b
    }

    @Test
    fun anEntryThatTriesToLeaveTheTargetFolderIsRefused() {
        val tar = File(folder.root, "evil.tar")
        val data = "pwned".toByteArray()
        tar.writeBytes(header("../evil.txt", data.size) + data.copyOf(512) + ByteArray(1024))
        val dst = folder.newFolder("safe")
        try {
            Tar.extract(tar, { true }, { it }, dst, quiet)
            org.junit.Assert.fail("the unsafe path must be refused")
        } catch (_: SecurityException) {
        }
        assertFalse(File(folder.root, "evil.txt").exists())
    }

    @Test
    fun garbageIsNotMistakenForATar() {
        val junk = File(folder.root, "junk.tar").also { it.writeBytes(ByteArray(2048) { (it % 251 + 1).toByte() }) }
        try {
            Tar.index(junk)
            org.junit.Assert.fail("not a tar")
        } catch (_: IOException) {
        }
    }

    @Test
    fun aLoneGzipFileIsOneEntryAndItsSizeComesFromTheTrailer() {
        val gz = File(folder.root, "notes.txt.gz")
        val text = "line\n".repeat(1000)
        GZIPOutputStream(gz.outputStream()).use { it.write(text.toByteArray()) }
        val items = Tar.index(gz)
        assertEquals(1, items.size)
        assertEquals("notes.txt", items[0].name)
        assertEquals(text.length.toLong(), items[0].size)
        val dst = folder.newFolder("gz")
        Tar.extract(gz, { true }, { it }, dst, quiet)
        assertEquals(text, File(dst, "notes.txt").readText())
    }

    @Test
    fun whichNamesAreTarFiles() {
        assertTrue(Tar.handles("a.tar.gz") && Tar.handles("A.TGZ") && Tar.handles("a.tar") && Tar.handles("a.gz"))
        assertFalse(Tar.handles("a.zip"))
        assertTrue(Tar.isGzipOnly("x.gz"))
        assertFalse(Tar.isGzipOnly("x.tar.gz"))
    }

    @Test
    fun anArchiveFileIsNeverPackedIntoItself() {
        val src = folder.newFolder("self")
        File(src, "a.txt").writeText("a")
        val out = File(src, "self.tar")
        Tar.create(listOf(src), out, false, quiet)
        assertFalse(Tar.index(out).any { it.name.endsWith("self.tar") })
    }

    @Test
    fun noGzipBytesAreWrittenForAPlainTar() {
        val src = folder.newFolder("plain")
        File(src, "a.txt").writeText("a")
        val out = ByteArrayOutputStream().let { File(folder.root, "p.tar") }
        Tar.create(listOf(File(src, "a.txt")), out, false, quiet)
        val first = out.readBytes().take(2)
        assertFalse(first[0] == 0x1f.toByte() && first[1] == 0x8b.toByte())
    }
}
