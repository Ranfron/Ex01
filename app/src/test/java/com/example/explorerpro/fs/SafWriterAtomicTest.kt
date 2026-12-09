// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** An in-memory DocStore with switches that make the provider fail in the ways the copy must survive. */
class MemoryDocStore : DocStore {
    var failCreateFileNamed: String? = null
    var failRename = false
    var failDelete = false
    var reportSizes = true
    var sizeLie: Long? = null
    var nowMs: Long = 0L

    private class Node(val id: String, var parent: String?, var name: String, val isDir: Boolean, val modified: Long) {
        val bytes = ByteArrayOutputStream()
    }

    private val nodes = LinkedHashMap<String, Node>()
    private var counter = 0

    private fun nextId(prefix: String): String = "$prefix${++counter}"

    fun names(): List<String> = nodes.values.map { it.name }

    private fun Node.toEntry(): DocEntry =
        DocEntry(id, name, isDir, if (reportSizes) bytes.size().toLong() else null, modified)

    override fun children(parentId: String): List<DocEntry> =
        nodes.values.filter { it.parent == parentId }.map { it.toEntry() }

    override fun info(docId: String): DocEntry? = nodes[docId]?.toEntry()

    override fun createDir(parentId: String, name: String): String {
        val id = nextId("d")
        nodes[id] = Node(id, parentId, name, true, nowMs)
        return id
    }

    override fun createFile(parentId: String, mime: String, name: String): String {
        if (name == failCreateFileNamed) throw IOException("provider refused $name")
        val id = nextId("f")
        nodes[id] = Node(id, parentId, name, false, nowMs)
        return id
    }

    override fun openInput(docId: String): InputStream =
        ByteArrayInputStream(nodes.getValue(docId).bytes.toByteArray())

    override fun openOutput(docId: String): OutputStream {
        val node = nodes.getValue(docId)
        node.bytes.reset()
        return node.bytes
    }

    override fun size(docId: String): Long? {
        if (!reportSizes) return null
        return sizeLie ?: nodes.getValue(docId).bytes.size().toLong()
    }

    override fun rename(docId: String, newName: String): String {
        if (failRename) throw IOException("cannot rename")
        nodes.getValue(docId).name = newName
        return docId
    }

    override fun delete(docId: String): Boolean {
        if (failDelete || !nodes.containsKey(docId)) return false
        val doomed = mutableListOf(docId)
        var i = 0
        while (i < doomed.size) {
            doomed.addAll(nodes.values.filter { it.parent == doomed[i] }.map { it.id })
            i++
        }
        doomed.forEach { nodes.remove(it) }
        return true
    }
}

class SafWriterAtomicTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val store = MemoryDocStore()

    private fun writer() = SafWriter(store) { "application/octet-stream" }

    private fun copy(source: File, cancelled: () -> Boolean = { false }): SafWriter.Stats =
        writer().copyInto("root", source, FileOps.NoTicker, cancelled)

    private fun expectIOException(block: () -> Unit): IOException {
        try {
            block()
            fail("expected an IOException")
        } catch (e: IOException) {
            return e
        }
        throw AssertionError("unreachable")
    }

    private fun folderWithTree(): File {
        val src = tmp.newFolder("src")
        File(src, "a").mkdirs()
        File(src, "a/b.txt").writeText("bb")
        File(src, "c.txt").writeText("c")
        return src
    }

    @Test
    fun copiesAFolderTreeAndLeavesNoPartialNames() {
        val stats = copy(folderWithTree())
        assertEquals(2, stats.files)
        assertEquals(0, stats.unverified)
        assertTrue(store.names().containsAll(listOf("src", "a", "b.txt", "c.txt")))
        assertTrue(store.names().none { it.startsWith(".partial-") })
    }

    @Test
    fun anEmptyFolderIsCreatedAndCountsNoFiles() {
        val src = tmp.newFolder("empty")
        val stats = copy(src)
        assertEquals(0, stats.files)
        assertEquals(listOf("empty"), store.names())
    }

    @Test
    fun anUnknownSizeKeepsTheCopyAndCountsIt() {
        store.reportSizes = false
        val src = tmp.root.resolve("x.bin").apply { writeText("abc") }
        val stats = copy(src)
        assertEquals(1, stats.files)
        assertEquals(1, stats.unverified)
        assertEquals(listOf("x.bin"), store.names())
    }

    @Test
    fun aSizeMismatchRemovesTheWholeItem() {
        store.sizeLie = 999L
        val src = tmp.root.resolve("x.bin").apply { writeText("abc") }
        val e = expectIOException { copy(src) }
        assertTrue(e.message!!.contains("size mismatch"))
        assertTrue(store.names().isEmpty())
    }

    @Test
    fun aFailureInsideAFolderRemovesTheWholeFolder() {
        store.failCreateFileNamed = ".partial-b.txt"
        val src = folderWithTree()
        expectIOException { copy(src) }
        assertTrue("nothing of the folder may be left: ${store.names()}", store.names().isEmpty())
    }

    @Test
    fun aRenameFailureRemovesThePartialFile() {
        store.failRename = true
        val src = tmp.root.resolve("x.bin").apply { writeText("abc") }
        expectIOException { copy(src) }
        assertTrue(store.names().isEmpty())
    }

    @Test
    fun cancellationRemovesTheWholeItem() {
        var calls = 0
        val src = folderWithTree()
        val e = expectIOException { copy(src) { ++calls >= 3 } }
        assertTrue(e.message!!.contains("cancelled"))
        assertTrue(store.names().isEmpty())
    }

    @Test
    fun aNameClashGetsANumber() {
        store.createFile("root", "text/plain", "a.txt")
        val src = tmp.root.resolve("a.txt").apply { writeText("x") }
        copy(src)
        assertTrue(store.names().contains("a (1).txt"))
    }

    @Test
    fun aCleanupThatCannotDeleteIsReported() {
        store.failRename = true
        store.failDelete = true
        val src = tmp.root.resolve("x.bin").apply { writeText("abc") }
        val e = expectIOException { copy(src) }
        assertTrue(e.message!!.contains("could not be removed"))
        assertTrue(store.names().any { it.startsWith(".partial-") })
    }

    @Test
    fun sweepRemovesOnlyOldPartialFiles() {
        store.nowMs = 1_000L
        store.createFile("root", "x", ".partial-old.bin")
        store.nowMs = System.currentTimeMillis()
        store.createFile("root", "x", ".partial-fresh.bin")
        store.createFile("root", "x", "keep.txt")
        val removed = writer().sweepOrphans("root", System.currentTimeMillis())
        assertEquals(1, removed)
        assertEquals(setOf(".partial-fresh.bin", "keep.txt"), store.names().toSet())
    }

    @Test
    fun sweepLooksInsideFolders() {
        store.nowMs = 1_000L
        val folder = store.createDir("root", "f")
        store.createFile(folder, "x", ".partial-deep.bin")
        assertEquals(1, writer().sweepOrphans("root", System.currentTimeMillis()))
        assertTrue(store.names().none { it.startsWith(".partial-") })
    }
}
