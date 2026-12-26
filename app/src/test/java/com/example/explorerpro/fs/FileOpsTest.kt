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
import java.util.zip.ZipFile

/** Copy, move and replace must never lose what was there before. */
class FileOpsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(path: String, text: String): File =
        File(tmp.root, path).apply {
            parentFile?.mkdirs()
            writeText(text)
        }

    private fun dir(path: String): File = File(tmp.root, path).apply { mkdirs() }

    private val cancelOnData = object : FileOps.Ticker {
        override fun tick(bytes: Long) {
            if (bytes > 0) throw IOException("cancelled")
        }

        override fun label(name: String) {
        }
    }

    @Test
    fun aCancelledReplaceKeepsTheOldFile() {
        val src = file("from/a.txt", "new")
        val old = file("to/a.txt", "old")
        assertThrows(IOException::class.java) { FileOps.copy(src, dir("to"), cancelOnData, Conflict.REPLACE) }
        assertEquals("old", old.readText())
        assertEquals(listOf("a.txt"), dir("to").list()!!.toList())
    }

    @Test
    fun replaceSwapsTheContentAndLeavesNothingBehind() {
        val src = file("from/a.txt", "new")
        val old = file("to/a.txt", "old")
        FileOps.copy(src, dir("to"), FileOps.NoTicker, Conflict.REPLACE)
        assertEquals("new", old.readText())
        assertEquals(listOf("a.txt"), dir("to").list()!!.toList())
    }

    @Test
    fun aFileCanReplaceAFolder() {
        val src = file("from/n", "file")
        file("to/n/inside.txt", "x")
        FileOps.move(src, dir("to"), FileOps.NoTicker, Conflict.REPLACE)
        assertEquals("file", File(tmp.root, "to/n").readText())
    }

    @Test
    fun theFolderThatHoldsTheSourceIsNeverReplacedByIt() {
        val src = file("to/x/x", "keep me")
        assertThrows(IOException::class.java) { FileOps.move(src, dir("to"), FileOps.NoTicker, Conflict.REPLACE) }
        assertThrows(IOException::class.java) { FileOps.copy(src, dir("to"), FileOps.NoTicker, Conflict.REPLACE) }
        assertEquals("keep me", src.readText())
    }

    @Test
    fun mergingNestedFoldersOfOneNameKeepsTheContent() {
        file("root/x/x/x/deep.txt", "deep")
        FileOps.move(File(tmp.root, "root/x/x"), dir("root"), FileOps.NoTicker, Conflict.REPLACE)
        val left = tmp.root.walkTopDown().filter { it.name == "deep.txt" }.toList()
        assertEquals(1, left.size)
        assertEquals("deep", left[0].readText())
    }

    @Test
    fun twoPickedFilesWithOneNameBothGoIntoTheZip() {
        val one = file("a/n.txt", "1")
        val two = file("b/n.txt", "2")
        val out = File(tmp.root, "out.zip")
        FileOps.zip(listOf(one, two), out, FileOps.NoTicker)
        ZipFile(out).use { zip ->
            assertTrue(zip.getEntry("n.txt") != null)
            assertTrue(zip.getEntry("n (1).txt") != null)
        }
    }
}
