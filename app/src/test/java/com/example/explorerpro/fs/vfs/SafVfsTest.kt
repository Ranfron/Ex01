// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.MemoryDocStore
import com.example.explorerpro.fs.Source
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class SafVfsTest {

    private val store = MemoryDocStore()
    private val tree = "content://tree/test"
    private val vfs = SafVfs({ _ -> store }) { name, isDir ->
        if (isDir) Kind.FOLDER else if (name.endsWith(".txt")) Kind.TEXT else Kind.OTHER
    }

    private fun saf(id: String, name: String) = Source.Saf(tree, id, name)

    @Test
    fun listsFoldersFirstWithSourcesSizesAndKinds() {
        runBlocking {
            store.createDir("root", "docs")
            val fid = store.createFile("root", "text/plain", "zeta.txt")
            store.openOutput(fid).write("abc".toByteArray())
            val items = vfs.list(saf("root", "root"))
            assertEquals(listOf("docs", "zeta.txt"), items.map { it.name })
            assertTrue(items[0].dir)
            assertEquals(fid, (items[1].source as Source.Saf).documentId)
            assertEquals(3L, items[1].size)
            assertEquals(Kind.TEXT, items[1].kind)
        }
    }

    @Test
    fun statReturnsTheMetadata() {
        runBlocking {
            val fid = store.createFile("root", "text/plain", "a.txt")
            store.openOutput(fid).write("hello".toByteArray())
            val meta = vfs.stat(saf(fid, "a.txt"))
            assertEquals("a.txt", meta.name)
            assertEquals(5L, meta.size)
        }
    }

    @Test
    fun statOfAMissingDocumentThrows() {
        runBlocking {
            try {
                vfs.stat(saf("nope", "nope"))
                fail("a missing document must throw")
            } catch (e: FileNotFoundException) {
                assertTrue(e.message!!.contains("Missing"))
            }
        }
    }

    @Test
    fun writeOverwritesAnExistingDocument() {
        runBlocking {
            val fid = store.createFile("root", "text/plain", "x.txt")
            store.openOutput(fid).write("old".toByteArray())
            assertEquals(4L, vfs.write(saf(fid, "x.txt"), "new!".byteInputStream()))
            assertEquals("new!", vfs.read(saf(fid, "x.txt")).use { it.readBytes().decodeToString() })
        }
    }

    @Test
    fun renameReturnsTheNewNameInASafSource() {
        runBlocking {
            val fid = store.createFile("root", "text/plain", "zeta.txt")
            val renamed = vfs.rename(saf(fid, "zeta.txt"), "alpha.txt") as Source.Saf
            assertEquals("alpha.txt", renamed.displayName)
            assertEquals(fid, renamed.documentId)
        }
    }

    @Test
    fun deleteRemovesTheDocument() {
        runBlocking {
            val fid = store.createFile("root", "text/plain", "gone.txt")
            assertTrue(vfs.delete(saf(fid, "gone.txt")))
            assertNull(store.info(fid))
        }
    }

    @Test
    fun localSourcesAreRefused() {
        runBlocking {
            try {
                vfs.list(Source.Local(File("/storage/emulated/0")))
                fail("a local source must be refused by SafVfs")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("granted-folder"))
            }
        }
    }
}
