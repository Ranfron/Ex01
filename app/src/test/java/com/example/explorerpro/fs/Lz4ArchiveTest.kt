// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Lz4ArchiveTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun lz4(src: File, dst: File) {
        src.inputStream().use { input ->
            FramedLZ4CompressorOutputStream(dst.outputStream().buffered()).use { out -> input.copyTo(out) }
        }
    }

    @Test
    fun lz4NamesAreRecognised() {
        assertTrue(Tar.isTar("backup.tar.lz4"))
        assertTrue(Tar.isTar("backup.TLZ4"))
        assertTrue(Tar.isGzipOnly("notes.txt.lz4"))
        assertTrue(Archives.canExtract("notes.txt.lz4"))
        assertEquals("backup", Archives.baseName("backup.tar.lz4"))
        assertEquals("backup", Archives.baseName("backup.tlz4"))
        assertEquals("notes.txt", Archives.baseName("notes.txt.lz4"))
        assertEquals(Kind.ARCHIVE, FileKinds.of("backup.tar.lz4", false))
        assertEquals(Kind.ARCHIVE, FileKinds.of("a.tbz2", false))
        assertEquals(Kind.ARCHIVE, FileKinds.of("a.txz", false))
    }

    @Test
    fun aTarLz4IsListedAndUnpacked() {
        val src = folder.newFolder("src")
        File(src, "a.txt").writeText("alpha")
        File(src, "sub").mkdir()
        File(src, "sub/b.txt").writeText("bravo")
        val tar = File(folder.root, "t.tar")
        Tar.create(listOf(File(src, "a.txt"), File(src, "sub")), tar, false, FileOps.NoTicker)
        val archive = File(folder.root, "t.tar.lz4")
        lz4(tar, archive)

        val names = Archives.list(archive, "").map { it.name }
        assertTrue(names.containsAll(listOf("a.txt", "sub")))

        val dst = File(folder.root, "out")
        Archives.extract(archive, emptyList(), "", dst, FileOps.NoTicker)
        assertEquals("alpha", File(dst, "a.txt").readText())
        assertEquals("bravo", File(dst, "sub/b.txt").readText())
    }

    @Test
    fun aSingleLz4FileIsUnpacked() {
        val plain = File(folder.root, "notes.txt").apply { writeText("some notes ".repeat(500)) }
        val archive = File(folder.root, "notes.txt.lz4")
        lz4(plain, archive)
        val dst = File(folder.root, "single")
        Archives.extract(archive, emptyList(), "", dst, FileOps.NoTicker)
        assertEquals(plain.readText(), File(dst, "notes.txt").readText())
        assertFalse(File(dst, "notes.txt.lz4").exists())
    }

    @Test
    fun theFirstBytesIdentifyLz4() {
        val plain = File(folder.root, "x.bin").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        val archive = File(folder.root, "no-extension")
        lz4(plain, archive)
        assertEquals(Kind.ARCHIVE, ContentSniff.detect(archive)?.kind)
    }

    @Test
    fun zstdNamesAreRecognisedWithoutLoadingTheLibrary() {
        assertTrue(Tar.isTar("backup.tar.zst"))
        assertTrue(Tar.isTar("backup.TZST"))
        assertTrue(Tar.isGzipOnly("notes.txt.zst"))
        assertTrue(Archives.canExtract("notes.txt.zst"))
        assertEquals("backup", Archives.baseName("backup.tar.zst"))
        assertEquals("backup", Archives.baseName("backup.tzst"))
        assertEquals("notes.txt", Archives.baseName("notes.txt.zst"))
        assertEquals(Kind.ARCHIVE, FileKinds.of("a.zst", false))
    }
}
