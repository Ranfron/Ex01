// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ZipEditTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun zipWith(vararg files: Pair<String, String>): File {
        val src = folder.newFolder("src-" + files.size + "-" + System.nanoTime())
        val list = files.map { (name, text) -> File(src, name).apply { parentFile?.mkdirs(); writeText(text) } }
        // pack the top-level entries of src
        val tops = src.listFiles()!!.toList()
        val zip = File(folder.root, "t-" + System.nanoTime() + ".zip")
        FileOps.zip(tops, zip, FileOps.NoTicker)
        check(list.isNotEmpty())
        return zip
    }

    private fun names(zip: File) = Archives.list(zip, "").map { it.name }.toSet()

    @Test
    fun namesToRemoveTakesAFolderWithEverythingInIt() {
        val all = listOf("a.txt", "d/", "d/x.txt", "d/e/y.txt", "dd/z.txt")
        assertEquals(listOf("a.txt"), ZipEdit.namesToRemove(all, listOf("a.txt")))
        assertEquals(listOf("d/", "d/x.txt", "d/e/y.txt"), ZipEdit.namesToRemove(all, listOf("d")))
        assertEquals(listOf("d/", "d/x.txt", "d/e/y.txt"), ZipEdit.namesToRemove(all, listOf("d/")))
        assertEquals(emptyList<String>(), ZipEdit.namesToRemove(all, listOf("missing")))
        assertEquals(emptyList<String>(), ZipEdit.namesToRemove(all, listOf("")))
    }

    @Test
    fun anEntryCanBeTakenOut() {
        val zip = zipWith("a.txt" to "A", "b.txt" to "B")
        assertTrue(ZipEdit.canEdit(zip))
        ZipEdit.remove(zip, listOf("a.txt"))
        assertEquals(setOf("b.txt"), names(zip))
    }

    @Test
    fun aFolderCanBeTakenOutWithItsContents() {
        val zip = zipWith("keep.txt" to "K", "d/x.txt" to "X", "d/e/y.txt" to "Y")
        ZipEdit.remove(zip, listOf("d"))
        assertEquals(setOf("keep.txt"), names(zip))
    }

    @Test
    fun filesAreAddedAtTheTopAndInAFolder() {
        val zip = zipWith("a.txt" to "A")
        val extra = folder.newFile("new.txt").apply { writeText("NEW") }
        val dir = folder.newFolder("pics").also { File(it, "p.txt").writeText("P") }

        ZipEdit.add(zip, listOf(extra), "", FileOps.NoTicker)
        ZipEdit.add(zip, listOf(dir), "", FileOps.NoTicker)
        assertTrue(names(zip).containsAll(setOf("a.txt", "new.txt", "pics")))

        ZipEdit.add(zip, listOf(extra), "docs", FileOps.NoTicker)
        assertTrue("docs" in names(zip))
        assertEquals(setOf("new.txt"), Archives.list(zip, "docs").map { it.name }.toSet())

        val out = folder.newFolder("out")
        Archives.extract(zip, emptyList(), "", out, FileOps.NoTicker)
        assertEquals("NEW", File(out, "new.txt").readText())
        assertEquals("P", File(out, "pics/p.txt").readText())
        assertEquals("NEW", File(out, "docs/new.txt").readText())
        assertEquals("A", File(out, "a.txt").readText())
    }

    @Test
    fun aFileOfTheSameNameIsReplaced() {
        val zip = zipWith("a.txt" to "old")
        val again = folder.newFile("a.txt").apply { writeText("new") }
        ZipEdit.add(zip, listOf(again), "", FileOps.NoTicker)
        val out = folder.newFolder("out2")
        Archives.extract(zip, emptyList(), "", out, FileOps.NoTicker)
        assertEquals("new", File(out, "a.txt").readText())
    }

    @Test
    fun onlyAPlainZipCanBeChanged() {
        assertFalse(ZipEdit.canEdit(File(folder.root, "none.zip")))
        val seven = folder.newFile("x.7z")
        assertFalse(ZipEdit.canEdit(seven))
        val protectedZip = File(folder.root, "p.zip")
        EncryptedZip.create(listOf(folder.newFile("s.txt")), protectedZip, "pw".toCharArray(), FileOps.NoTicker)
        assertFalse(ZipEdit.canEdit(protectedZip))
    }
}
