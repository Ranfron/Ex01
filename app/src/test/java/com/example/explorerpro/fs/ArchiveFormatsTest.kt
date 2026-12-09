// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

class ArchiveFormatsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun tarWith(out: OutputStream, name: String, body: String) {
        TarArchiveOutputStream(out).use { tar ->
            val bytes = body.toByteArray()
            val entry = TarArchiveEntry(name)
            entry.size = bytes.size.toLong()
            tar.putArchiveEntry(entry)
            tar.write(bytes)
            tar.closeArchiveEntry()
        }
    }

    @Test
    fun aTarBz2IsListedAndItsFileRead() {
        val archive = File(tmp.root, "data.tar.bz2")
        tarWith(BZip2CompressorOutputStream(FileOutputStream(archive)), "a.txt", "hello")
        assertEquals(listOf("a.txt"), Tar.index(archive).map { it.name })
        val out = File(tmp.root, "out1.txt")
        Tar.readTo(archive, "a.txt", out)
        assertEquals("hello", out.readText())
    }

    @Test
    fun aTarXzIsListedAndItsFileRead() {
        val archive = File(tmp.root, "data.tar.xz")
        tarWith(XZOutputStream(FileOutputStream(archive), LZMA2Options()), "a.txt", "hello")
        assertEquals(listOf("a.txt"), Tar.index(archive).map { it.name })
        val out = File(tmp.root, "out2.txt")
        Tar.readTo(archive, "a.txt", out)
        assertEquals("hello", out.readText())
    }

    @Test
    fun aSingleBz2IsOneFileWithoutItsSuffix() {
        val file = File(tmp.root, "note.txt.bz2")
        BZip2CompressorOutputStream(FileOutputStream(file)).use { it.write("note".toByteArray()) }
        assertEquals(listOf("note.txt"), Tar.index(file).map { it.name })
        val out = File(tmp.root, "note.txt")
        Tar.readTo(file, "note.txt", out)
        assertEquals("note", out.readText())
    }

    @Test
    fun aSingleXzIsOneFileWithoutItsSuffix() {
        val file = File(tmp.root, "data.csv.xz")
        XZOutputStream(FileOutputStream(file), LZMA2Options()).use { it.write("a,b".toByteArray()) }
        assertEquals(listOf("data.csv"), Tar.index(file).map { it.name })
        val out = File(tmp.root, "data.csv")
        Tar.readTo(file, "data.csv", out)
        assertEquals("a,b", out.readText())
    }

    @Test
    fun theNewFormatsAreHandledAndTheOldOnesStillAre() {
        assertTrue(Tar.handles("x.tar.bz2"))
        assertTrue(Tar.handles("x.tbz2"))
        assertTrue(Tar.handles("x.tar.xz"))
        assertTrue(Tar.handles("x.bz2"))
        assertTrue(Tar.handles("x.xz"))
        assertTrue(Tar.handles("x.tar.gz"))
        assertFalse(Tar.handles("x.zip"))
        assertFalse(Tar.handles("x.7z"))
    }

    @Test
    fun theFolderNameOfAnArchiveDropsTheNewSuffixes() {
        assertEquals("photos", Archives.baseName("photos.tar.xz"))
        assertEquals("photos", Archives.baseName("photos.tar.bz2"))
        assertEquals("data", Archives.baseName("data.xz"))
    }
}
