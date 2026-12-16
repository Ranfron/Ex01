// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** New archives in every format the name can ask for: written here, read back with the readers of the app. */
class CreateFormatsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun sample(): List<File> {
        val src = folder.newFolder("src")
        File(src, "a.txt").writeText("alpha ".repeat(300))
        File(src, "sub").mkdir()
        File(src, "sub/b.txt").writeText("bravo")
        return listOf(File(src, "a.txt"), File(src, "sub"))
    }

    private fun roundTrip(archive: File) {
        val names = Archives.list(archive, "").map { it.name }
        assertTrue("$names", names.containsAll(listOf("a.txt", "sub")))
        val dst = folder.newFolder("out-" + archive.name)
        Archives.extract(archive, emptyList(), "", dst, FileOps.NoTicker)
        assertEquals("alpha ".repeat(300), File(dst, "a.txt").readText())
        assertEquals("bravo", File(dst, "sub/b.txt").readText())
    }

    @Test
    fun theNameChoosesThePacking() {
        assertEquals(Tar.Packing.GZIP, Tar.packingFor("x.tar.gz"))
        assertEquals(Tar.Packing.GZIP, Tar.packingFor("X.TGZ"))
        assertEquals(Tar.Packing.BZIP2, Tar.packingFor("x.tar.bz2"))
        assertEquals(Tar.Packing.BZIP2, Tar.packingFor("x.tbz2"))
        assertEquals(Tar.Packing.XZ, Tar.packingFor("x.tar.xz"))
        assertEquals(Tar.Packing.XZ, Tar.packingFor("x.txz"))
        assertEquals(Tar.Packing.LZ4, Tar.packingFor("x.tar.lz4"))
        assertEquals(Tar.Packing.ZSTD, Tar.packingFor("x.tar.zst"))
        assertEquals(Tar.Packing.ZSTD, Tar.packingFor("x.TZST"))
        assertEquals(Tar.Packing.NONE, Tar.packingFor("x.tar"))
        assertNull(Tar.packingFor("x.zip"))
        assertNull(Tar.packingFor("x.7z"))
        assertNull(Tar.packingFor("x.gz"))
        assertNull(Tar.packingFor("x.zst")) // a lone .zst is one compressed file, not a tar
    }

    @Test
    fun aTarBz2CanBeReadBack() {
        val out = File(folder.root, "t.tar.bz2")
        Tar.create(sample(), out, Tar.Packing.BZIP2, FileOps.NoTicker)
        roundTrip(out)
    }

    @Test
    fun aTarXzCanBeReadBack() {
        val out = File(folder.root, "t.tar.xz")
        Tar.create(sample(), out, Tar.Packing.XZ, FileOps.NoTicker)
        roundTrip(out)
    }

    @Test
    fun aTarLz4CanBeReadBack() {
        val out = File(folder.root, "t.tar.lz4")
        Tar.create(sample(), out, Tar.Packing.LZ4, FileOps.NoTicker)
        roundTrip(out)
    }

    @Test
    fun aTarGzStillWorksThroughTheOldCall() {
        val out = File(folder.root, "t.tar.gz")
        Tar.create(sample(), out, true, FileOps.NoTicker)
        roundTrip(out)
    }

    @Test
    fun aSevenZipCanBeReadBack() {
        val out = File(folder.root, "t.7z")
        SevenZip.create(sample(), out, FileOps.NoTicker)
        roundTrip(out)
    }
}
