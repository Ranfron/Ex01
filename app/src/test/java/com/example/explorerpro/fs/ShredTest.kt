package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ShredTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker

    @Test
    fun shreddingDeletesTheFileAndCountsTheBytesItWrote() {
        val f = folder.newFile("secret.txt").also { it.writeBytes("SECRET-MARKER ".repeat(5000).toByteArray()) }
        val size = f.length()
        val ticker = object : FileOps.Ticker {
            var n = 0L
            override fun tick(bytes: Long) {
                n += bytes
            }

            override fun label(name: String) {}
        }
        assertTrue(Shred.delete(f, ticker))
        assertFalse(f.exists())
        assertEquals(size, ticker.n)
        assertEquals(0, folder.root.listFiles()!!.size) // the renamed copy is gone too
    }

    @Test
    fun overwriteReallyDestroysTheContentNotJustTheName() {
        val f = folder.newFile("g.bin").also { it.writeBytes(ByteArray(100_000) { 1 }) }
        val link = File(folder.root, "g.link")
        try {
            Files.createLink(link.toPath(), f.toPath()) // a second name for the same data: it sees what overwrite leaves behind
        } catch (e: Exception) {
            assumeNoException(e) // a file system without hard links
        }
        Shred.overwrite(f, quiet)
        assertEquals(0L, link.length())
    }

    @Test
    fun foldersAreShreddedWithEverythingInThem() {
        val tree = folder.newFolder("tree")
        File(tree, "a/b").mkdirs()
        File(tree, "a/b/f.txt").writeText("data")
        File(tree, "r.txt").writeText("r")
        assertTrue(Shred.delete(tree, quiet))
        assertFalse(tree.exists())
    }

    @Test
    fun aLinkIsRemovedButWhatItPointsToIsLeftAlone() {
        val target = folder.newFile("outside.txt").also { it.writeText("keep me") }
        val dir = folder.newFolder("tree")
        try {
            Files.createSymbolicLink(File(dir, "lnk").toPath(), target.toPath())
        } catch (e: Exception) {
            assumeNoException(e)
        }
        assertTrue(Shred.delete(dir, quiet))
        assertEquals("keep me", target.readText())
    }

    @Test
    fun anEmptyFileIsFine() {
        val f = folder.newFile("empty")
        assertTrue(Shred.delete(f, quiet))
        assertFalse(f.exists())
    }
}
