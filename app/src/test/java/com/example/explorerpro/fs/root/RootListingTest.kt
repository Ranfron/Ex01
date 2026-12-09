// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootListingTest {

    @Test
    fun parsesFolderAndFileLines() {
        val folder = RootListing.parse("directory|4096|1700000000|/sdcard/DCIM")!!
        assertTrue(folder.isDir)
        assertEquals("/sdcard/DCIM", folder.path)
        assertEquals(1_700_000_000_000L, folder.modified)

        val file = RootListing.parse("regular file|12|1700000001|/sdcard/a b.txt")!!
        assertFalse(file.isDir)
        assertEquals(12L, file.size)
        assertEquals("/sdcard/a b.txt", file.path)
    }

    @Test
    fun keepsPipeCharactersInsideNames() {
        assertEquals("/sdcard/a|b.txt", RootListing.parse("regular file|1|0|/sdcard/a|b.txt")!!.path)
    }

    @Test
    fun rejectsLinesWithTheWrongShape() {
        assertNull(RootListing.parse("not a stat line"))
    }
}
