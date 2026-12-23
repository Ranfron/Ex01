// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The duplicate and junk searches report what they have while they run. */
class LiveScanTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker

    private fun write(name: String, size: Int, fill: Int): File =
        File(folder.root, name).apply { writeBytes(ByteArray(size) { fill.toByte() }) }

    @Test
    fun duplicateGroupsAreReportedWhileSearchingAndOnlyGrow() {
        write("big1", 9000, 1)
        write("big2", 9000, 1)
        write("small1", 2000, 2)
        write("small2", 2000, 2)
        write("alone", 3000, 3)
        val reports = ArrayList<List<List<String>>>()
        val result = Duplicates.find(folder.root, false, quiet) { groups ->
            reports.add(groups.map { g -> g.map { it.name }.sorted() })
        }
        assertEquals(2, reports.size)
        // the size that can free the most is compared first, and a later report only adds to the earlier one
        assertEquals(listOf(listOf("big1", "big2")), reports[0])
        assertEquals(listOf(listOf("big1", "big2"), listOf("small1", "small2")), reports[1])
        assertEquals(2, result.size)
        assertEquals(9000L, result[0][0].length())
    }

    @Test
    fun junkIsReportedWhileWalking() {
        val sub = File(folder.root, "sub").apply { mkdirs() }
        File(sub, "a.tmp").writeText("x")
        val deeper = File(sub, "deeper").apply { mkdirs() }
        File(deeper, "keep.txt").writeText("keep")
        val seen = ArrayList<Int>()
        val result = JunkFinder.find(folder.root, false, quiet) { seen.add(it.size) }
        assertTrue(seen.size >= 3) // once for every folder visited
        assertEquals(seen.sorted(), seen) // the list only grows
        assertTrue(result.any { it.file.name == "a.tmp" })
    }
}
