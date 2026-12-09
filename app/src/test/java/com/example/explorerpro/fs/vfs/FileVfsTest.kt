// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.Source
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class FileVfsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val vfs = FileVfs { name, isDir ->
        if (isDir) Kind.FOLDER else if (name.endsWith(".txt")) Kind.TEXT else Kind.OTHER
    }

    @Test
    fun listSortsFoldersFirstAndKeepsSizesAndKinds() {
        val root = tmp.newFolder("root")
        File(root, "zeta.txt").writeText("abc")
        File(root, "alpha.bin").writeText("xy")
        File(root, "docs").mkdir()
        runBlocking {
            val items = vfs.list(Source.Local(root))
            assertEquals(listOf("docs", "alpha.bin", "zeta.txt"), items.map { it.name })
            assertTrue(items[0].dir)
            assertEquals(3L, items[2].size)
            assertEquals(Kind.TEXT, items[2].kind)
        }
    }

    @Test
    fun statReturnsTheMetadataOfAnExistingItem() {
        val file = File(tmp.root, "a.txt").apply { writeText("hello") }
        runBlocking {
            val meta = vfs.stat(Source.Local(file))
            assertEquals("a.txt", meta.name)
            assertFalse(meta.isDir)
            assertEquals(5L, meta.size)
        }
    }

    @Test
    fun statOfAMissingItemThrows() {
        runBlocking {
            try {
                vfs.stat(Source.Local(File(tmp.root, "nope.txt")))
                fail("a missing item must throw")
            } catch (e: FileNotFoundException) {
                assertTrue(e.message!!.contains("Missing"))
            }
        }
    }

    @Test
    fun writeThenReadRoundTripsAndCreatesFolders() {
        val target = Source.Local(File(tmp.root, "sub/out.txt"))
        runBlocking {
            assertEquals(5L, vfs.write(target, "hello".byteInputStream()))
            val text = vfs.read(target).use { it.readBytes().decodeToString() }
            assertEquals("hello", text)
        }
    }

    @Test
    fun renameMovesTheFileToTheNewName() {
        val file = File(tmp.root, "old.txt").apply { writeText("x") }
        runBlocking {
            val renamed = vfs.rename(Source.Local(file), "new.txt") as Source.Local
            assertFalse(file.exists())
            assertTrue(renamed.file.exists())
            assertEquals("new.txt", renamed.file.name)
        }
    }

    @Test
    fun renameRefusesAnExistingName() {
        val old = File(tmp.root, "old.txt").apply { writeText("x") }
        File(tmp.root, "new.txt").writeText("y")
        runBlocking {
            try {
                vfs.rename(Source.Local(old), "new.txt")
                fail("renaming onto an existing name must fail")
            } catch (e: IOException) {
                assertTrue(old.exists())
            }
        }
    }

    @Test
    fun renameRefusesAFolderSeparatorInTheName() {
        val file = File(tmp.root, "a.txt").apply { writeText("x") }
        runBlocking {
            try {
                vfs.rename(Source.Local(file), "x/y.txt")
                fail("a separator in a name must be refused")
            } catch (e: IllegalArgumentException) {
                assertTrue(file.exists())
            }
        }
    }

    @Test
    fun deleteRemovesAFolderWithItsContentsAndReportsAMissingItem() {
        val folder = tmp.newFolder("gone")
        File(folder, "inside.txt").writeText("x")
        runBlocking {
            assertTrue(vfs.delete(Source.Local(folder)))
            assertFalse(folder.exists())
            assertFalse(vfs.delete(Source.Local(folder)))
        }
    }

    @Test
    fun grantedFolderSourcesAreNotHandledYet() {
        runBlocking {
            try {
                vfs.list(Source.Saf("content://tree", "doc", "photos"))
                fail("granted folders must be refused until Tier 0.4")
            } catch (e: UnsupportedOperationException) {
                assertTrue(e.message!!.contains("Tier 0.4"))
            }
        }
    }
}
