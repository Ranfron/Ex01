// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Random

class SplitZipTest {

    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun cleanUp() = ArchivePasswords.clear()

    /** Files of random (incompressible) bytes, so that the pieces really are needed. */
    private fun bigFiles(): List<File> {
        val src = folder.newFolder("src")
        val r = Random(7)
        return listOf("a.bin" to 150_000, "b.bin" to 120_000).map { (name, size) ->
            File(src, name).also { it.writeBytes(ByteArray(size).also(r::nextBytes)) }
        }
    }

    @Test
    fun filesAreCutIntoPiecesAndReadBackWhole() {
        val files = bigFiles()
        val out = File(folder.root, "big.zip")
        EncryptedZip.createSplit(files, out, EncryptedZip.MIN_SPLIT)

        val pieces = EncryptedZip.pieces(out)
        assertTrue("pieces: $pieces", pieces.size >= 3)
        assertTrue(pieces.all { it.name.startsWith("big.z") })
        assertTrue(EncryptedZip.isSplit(out))
        assertTrue(EncryptedZip.needsZip4j(out))

        assertEquals(setOf("a.bin", "b.bin"), Archives.list(out, "").map { it.name }.toSet())
        val dst = folder.newFolder("out")
        Archives.extract(out, emptyList(), "", dst, FileOps.NoTicker)
        files.forEach { assertTrue(it.name, it.readBytes().contentEquals(File(dst, it.name).readBytes())) }
    }

    @Test
    fun oneFolderCanBeSplitToo() {
        val files = bigFiles()
        val out = File(folder.root, "dir.zip")
        EncryptedZip.createSplit(listOf(files[0].parentFile!!), out, EncryptedZip.MIN_SPLIT)
        val dst = folder.newFolder("out2")
        Archives.extract(out, emptyList(), "", dst, FileOps.NoTicker)
        assertEquals(files[0].length(), File(dst, "src/a.bin").length())
    }

    @Test
    fun aMixOfFoldersAndFilesIsRefused() {
        val files = bigFiles()
        val mix = listOf(files[0], folder.newFolder("other"))
        try {
            EncryptedZip.createSplit(mix, File(folder.root, "mix.zip"), EncryptedZip.MIN_SPLIT)
            fail("should be refused")
        } catch (e: IOException) {
            assertFalse(File(folder.root, "mix.zip").exists())
        }
    }

    @Test
    fun aPieceBelowTheMinimumIsRefused() {
        try {
            EncryptedZip.createSplit(bigFiles(), File(folder.root, "tiny.zip"), 1000)
            fail("should be refused")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("at least"))
        }
    }

    @Test
    fun anOrdinaryZipIsNotSplit() {
        val f = folder.newFile("x.txt").apply { writeText("x") }
        val zip = File(folder.root, "plain.zip")
        FileOps.zip(listOf(f), zip, FileOps.NoTicker)
        assertFalse(EncryptedZip.isSplit(zip))
        assertFalse(EncryptedZip.needsZip4j(zip))
        assertFalse(ZipEdit.canEdit(File(folder.root, "none.zip")))
    }

    @Test
    fun aSplitZipIsNotEditedInPlace() {
        val out = File(folder.root, "s.zip")
        EncryptedZip.createSplit(bigFiles(), out, EncryptedZip.MIN_SPLIT)
        assertFalse(ZipEdit.canEdit(out))
    }

    @Test
    fun aFileThatIsNotAZipIsNotSplit() {
        assertFalse(EncryptedZip.isSplit(folder.newFile("no.zip").apply { writeText("short") }))
        assertFalse(EncryptedZip.isSplit(File(folder.root, "missing.zip")))
    }
}
