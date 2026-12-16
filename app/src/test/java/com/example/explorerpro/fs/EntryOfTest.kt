// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

/** `Entry.of` reads a file's attributes with one call; the result must match what the `File` calls say. */
class EntryOfTest {

    private inline fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("entryof").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aPlainFileHasItsSizeAndTime() = withTempDir { dir ->
        val f = File(dir, "a.txt").apply { writeText("hello") }
        val e = Entry.of(f)
        assertFalse(e.dir)
        assertEquals(5L, e.size)
        assertTrue(abs(e.modified - f.lastModified()) < 1000L)
        assertEquals(Kind.TEXT, e.kind)
    }

    @Test
    fun aFolderHasSizeZero() = withTempDir { dir ->
        val sub = File(dir, "sub").apply { mkdir() }
        File(sub, "x.bin").writeBytes(ByteArray(100))
        val e = Entry.of(sub)
        assertTrue(e.dir)
        assertEquals(0L, e.size)
        assertEquals(Kind.FOLDER, e.kind)
    }

    @Test
    fun aMissingFileDoesNotThrowAndLooksEmpty() = withTempDir { dir ->
        val e = Entry.of(File(dir, "gone.txt"))
        assertFalse(e.dir)
        assertEquals(0L, e.size)
        assertEquals(0L, e.modified)
    }

    @Test
    fun aLinkToAFolderIsAFolder() = withTempDir { dir ->
        val target = File(dir, "real").apply { mkdir() }
        val link = File(dir, "link")
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
        } catch (e: Exception) {
            return@withTempDir // this system cannot make links: nothing to check
        }
        assertTrue(Entry.of(link).dir)
    }

    @Test
    fun aBrokenLinkDoesNotThrowAndIsNotAFolder() = withTempDir { dir ->
        val link = File(dir, "dangling")
        try {
            Files.createSymbolicLink(link.toPath(), File(dir, "nothing").toPath())
        } catch (e: Exception) {
            return@withTempDir
        }
        val e = Entry.of(link)
        assertFalse(e.dir)
        assertEquals(0L, e.size)
    }
}
