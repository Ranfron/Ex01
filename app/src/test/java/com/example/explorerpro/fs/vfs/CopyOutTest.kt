// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.DocStore
import com.example.explorerpro.fs.DocEntry
import com.example.explorerpro.fs.MemoryDocStore
import com.example.explorerpro.fs.Source
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A store whose reads always fail, to check that a failed copy leaves nothing behind. */
private class ReadsFail(inner: DocStore) : DocStore by inner {
    override fun openInput(docId: String): InputStream = throw IOException("provider refused read")
}

class CopyOutTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val store = MemoryDocStore()
    private val tree = "content://tree/t"
    private val vfs = SafVfs({ _ -> store }) { _, _ -> com.example.explorerpro.fs.Kind.OTHER }

    private fun saf(id: String, name: String) = Source.Saf(tree, id, name)

    private fun file(parent: String, name: String, body: String): String {
        val id = store.createFile(parent, "text/plain", name)
        val out: OutputStream = store.openOutput(id)
        out.write(body.toByteArray())
        return id
    }

    @Test
    fun copiesAFileOutAndLeavesNoPartialName() {
        val id = file("root", "a.txt", "hello")
        val dest = tmp.newFolder("dest")
        runBlocking {
            val report = CopyOut(vfs).copyAll(listOf(saf(id, "a.txt")), dest) { false }
            assertEquals(1, report.verified.size)
        }
        assertEquals("hello", File(dest, "a.txt").readText())
        assertTrue(dest.list()!!.none { it.startsWith(".partial-") })
    }

    @Test
    fun copiesAFolderTreeWithItsSubfolders() {
        val docs = store.createDir("root", "docs")
        file(docs, "x.txt", "x")
        val sub = store.createDir(docs, "s")
        file(sub, "y.txt", "yy")
        val dest = tmp.newFolder("dest")
        runBlocking {
            val report = CopyOut(vfs).copyAll(listOf(saf(docs, "docs")), dest) { false }
            assertEquals(1, report.verified.size)
        }
        assertEquals("x", File(dest, "docs/x.txt").readText())
        assertEquals("yy", File(dest, "docs/s/y.txt").readText())
    }

    @Test
    fun aClashingNameGetsANumber() {
        val id = file("root", "a.txt", "new")
        val dest = tmp.newFolder("dest")
        File(dest, "a.txt").writeText("old")
        runBlocking { CopyOut(vfs).copyAll(listOf(saf(id, "a.txt")), dest) { false } }
        assertEquals("old", File(dest, "a.txt").readText())
        assertEquals("new", File(dest, "a (1).txt").readText())
    }

    @Test
    fun anUnknownSizeIsKeptAndCountedAsUnverified() {
        store.reportSizes = false
        val id = file("root", "a.txt", "hello")
        val dest = tmp.newFolder("dest")
        runBlocking {
            val report = CopyOut(vfs).copyAll(listOf(saf(id, "a.txt")), dest) { false }
            assertEquals(1, report.unverified.size)
            assertTrue(report.failed.isEmpty())
        }
        assertEquals("hello", File(dest, "a.txt").readText())
    }

    @Test
    fun aFailedReadLeavesNothingBehind() {
        val failing = SafVfs({ _ -> ReadsFail(store) }) { _, _ -> com.example.explorerpro.fs.Kind.OTHER }
        val id = file("root", "a.txt", "hello")
        val dest = tmp.newFolder("dest")
        runBlocking {
            val report = CopyOut(failing).copyAll(listOf(saf(id, "a.txt")), dest) { false }
            assertEquals(1, report.failed.size)
        }
        assertTrue(dest.list()!!.isEmpty())
    }

    @Test
    fun cancellationLeavesTheItemsNotStarted() {
        val id = file("root", "a.txt", "hello")
        val dest = tmp.newFolder("dest")
        runBlocking {
            val report = CopyOut(vfs).copyAll(listOf(saf(id, "a.txt")), dest) { true }
            assertTrue(report.cancelled)
            assertEquals(1, report.notStarted.size)
            assertTrue(report.results.isEmpty())
        }
    }
}
