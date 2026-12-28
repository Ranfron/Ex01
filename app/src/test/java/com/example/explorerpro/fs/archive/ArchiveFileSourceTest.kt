// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.archive

import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.SevenZip
import com.example.explorerpro.fs.Tar
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveFileSourceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun cache() = File(tmp.root, "cache")

    private fun zipWithStored(): File {
        val file = File(tmp.root, "photos.zip")
        val data = "0123456789".toByteArray()
        val crc = CRC32().apply { update(data) }
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("trip/"))
            out.closeEntry()
            val stored = ZipEntry("nums.txt").apply {
                method = ZipEntry.STORED
                size = data.size.toLong()
                compressedSize = data.size.toLong()
                this.crc = crc.value
            }
            out.putNextEntry(stored)
            out.write(data)
            out.closeEntry()
            out.putNextEntry(ZipEntry("trip/day1/a.txt"))
            out.write("hello".toByteArray())
            out.closeEntry()
        }
        return file
    }

    private fun tarWithFile(): File {
        val src = File(tmp.root, "a.txt").apply { writeText("hello world") }
        val out = File(tmp.root, "bundle.tar")
        Tar.create(listOf(src), out, Tar.Packing.NONE, FileOps.NoTicker)
        return out
    }

    @Test
    fun foldersAndFilesAreListedInAZip() {
        val source = ArchiveFileSource(zipWithStored(), cache())
        assertEquals(listOf("trip", "nums.txt"), source.list("/").map { it.name })
        assertEquals(listOf("day1"), source.list("/trip").map { it.name })
        assertTrue(source.stat("/trip/day1")!!.isDir)
        assertEquals(5L, source.stat("/trip/day1/a.txt")!!.size)
        assertNull(source.stat("/missing"))
    }

    @Test
    fun aStoredZipEntryCanBeReadFromAnyOffset() {
        val source = ArchiveFileSource(zipWithStored(), cache())
        source.openRead("/nums.txt").use { assertArrayEquals("0123456789".toByteArray(), it.readBytes()) }
        source.openRead("/nums.txt", 4).use { assertArrayEquals("456789".toByteArray(), it.readBytes()) }
        assertFalse(cache().exists() && cache().listFiles().orEmpty().isNotEmpty())
    }

    @Test
    fun aCompressedZipEntryIsExtractedOnceAndReadFromThere() {
        val source = ArchiveFileSource(zipWithStored(), cache())
        source.openRead("/trip/day1/a.txt", 2).use { assertArrayEquals("llo".toByteArray(), it.readBytes()) }
        assertTrue(cache().listFiles().orEmpty().isNotEmpty())
        source.close()
        assertTrue(cache().listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aTarEntryIsReadWithASeek() {
        val source = ArchiveFileSource(tarWithFile(), cache())
        source.openRead("/a.txt", 6).use { assertArrayEquals("world".toByteArray(), it.readBytes()) }
        assertThrows(IOException::class.java) { source.openRead("/a.txt", 999) }
    }

    @Test
    fun aFileCanBeAddedToATarAndTheListChanges() {
        val archive = tarWithFile()
        val source = ArchiveFileSource(archive, cache())
        source.write("/dir/new.txt", ByteArrayInputStream("new".toByteArray()), 3)
        assertEquals(listOf("new.txt"), source.list("/dir").map { it.name })
        source.openRead("/dir/new.txt").use { assertArrayEquals("new".toByteArray(), it.readBytes()) }
    }

    @Test
    fun aFileCanBeRenamedAndDeletedInATar() {
        val source = ArchiveFileSource(tarWithFile(), cache())
        source.rename("/a.txt", "/b.txt")
        assertNull(source.stat("/a.txt"))
        source.openRead("/b.txt").use { assertArrayEquals("hello world".toByteArray(), it.readBytes()) }
        source.delete("/b.txt", false)
        assertTrue(source.list("/").isEmpty())
    }

    @Test
    fun aFolderCanBeMadeInATar() {
        val source = ArchiveFileSource(tarWithFile(), cache())
        source.mkdir("/made")
        assertTrue(source.stat("/made")!!.isDir)
    }

    @Test
    fun aSevenZipEntryIsExtractedAndRead() {
        val src = File(tmp.root, "s.txt").apply { writeText("seven") }
        val archive = File(tmp.root, "pack.7z")
        SevenZip.create(listOf(src), archive, FileOps.NoTicker)
        val source = ArchiveFileSource(archive, cache())
        source.openRead("/s.txt", 2).use { assertArrayEquals("ven".toByteArray(), it.readBytes()) }
    }

    @Test
    fun aChangedArchiveIsIndexedAgain() {
        val file = tarWithFile()
        val source = ArchiveFileSource(file, cache())
        assertEquals(1, source.list("/").size)
        val other = File(tmp.root, "x.txt").apply { writeText("x") }
        Tar.create(listOf(other), file, Tar.Packing.NONE, FileOps.NoTicker)
        // Both tars are the same size, so make sure the time differs even on a fast machine.
        file.setLastModified(file.lastModified() + 5_000)
        assertEquals(listOf("x.txt"), source.list("/").map { it.name })
    }
}
