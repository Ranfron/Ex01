// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ArchiveEditTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(path: String, text: String): File =
        File(tmp.root, path).apply {
            parentFile?.mkdirs()
            writeText(text)
        }

    private fun tarNames(f: File) = Tar.index(f).map { it.name }.toSet()

    private fun sevenNames(f: File) = SevenZip.index(f).map { it.name }.toSet()

    @Test
    fun aTarGzGainsAndLosesEntries() {
        val out = File(tmp.root, "a.tar.gz")
        Tar.create(listOf(file("in/one.txt", "1"), file("in/two.txt", "2")), out, Tar.Packing.GZIP, FileOps.NoTicker)
        ArchiveEdit.add(out, listOf(file("more/three.txt", "3")), "sub", FileOps.NoTicker)
        assertEquals(setOf("one.txt", "two.txt", "sub/three.txt"), tarNames(out))
        ArchiveEdit.remove(out, listOf("sub", "one.txt"), FileOps.NoTicker)
        assertEquals(setOf("two.txt"), tarNames(out))
    }

    @Test
    fun aSevenZipGainsAndLosesEntries() {
        val out = File(tmp.root, "a.7z")
        SevenZip.create(listOf(file("in/one.txt", "1")), out, FileOps.NoTicker)
        ArchiveEdit.add(out, listOf(file("more/two.txt", "22")), "", FileOps.NoTicker)
        assertEquals(setOf("one.txt", "two.txt"), sevenNames(out))
        ArchiveEdit.remove(out, listOf("one.txt"), FileOps.NoTicker)
        assertEquals(setOf("two.txt"), sevenNames(out))
    }

    @Test
    fun anArchiveIsNeverAddedToItself() {
        val out = File(tmp.root, "box/a.tar")
        out.parentFile!!.mkdirs()
        Tar.create(listOf(file("in/one.txt", "1")), out, Tar.Packing.NONE, FileOps.NoTicker)
        assertThrows(IOException::class.java) { ArchiveEdit.add(out, listOf(out), "", FileOps.NoTicker) }
        assertThrows(IOException::class.java) {
            ArchiveEdit.add(out, listOf(out.parentFile!!), "", FileOps.NoTicker)
        }
        assertTrue(out.isFile)
    }
}
