// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DuplicatesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun write(name: String, bytes: ByteArray): File = File(tmp.root, name).apply { writeBytes(bytes) }

    @Test
    fun identicalFilesAreGrouped() {
        val a = write("a.bin", ByteArray(4096) { 7 })
        val b = write("b.bin", ByteArray(4096) { 7 })
        val groups = Duplicates.groupSameContent(listOf(a, b), FileOps.NoTicker)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].size)
    }

    @Test
    fun sameSizeAndSameEdgesButADifferentMiddleAreNotDuplicates() {
        val size = 300 * 1024
        val one = ByteArray(size) { 1 }
        val two = ByteArray(size) { 1 }
        two[size / 2] = 2
        val a = write("one.bin", one)
        val b = write("two.bin", two)
        assertEquals(Duplicates.sampleKey(a), Duplicates.sampleKey(b))
        assertTrue(Duplicates.groupSameContent(listOf(a, b), FileOps.NoTicker).isEmpty())
    }

    @Test
    fun aDifferenceInTheLastByteShowsInTheSample() {
        val size = 200 * 1024
        val one = ByteArray(size) { 1 }
        val two = ByteArray(size) { 1 }
        two[size - 1] = 2
        assertNotEquals(Duplicates.sampleKey(write("p.bin", one)), Duplicates.sampleKey(write("q.bin", two)))
    }

    @Test
    fun aSingleFileIsNeverAGroup() {
        val a = write("solo.bin", ByteArray(4096) { 3 })
        assertTrue(Duplicates.groupSameContent(listOf(a), FileOps.NoTicker).isEmpty())
    }
}
