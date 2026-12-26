// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.shizuku

import com.example.explorerpro.shizuku.ShizukuListing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuListingTest {

    @Test
    fun foldersAndFilesAreToldApart() {
        val bytes = "/storage/emulated/0/Android\u0000 41ed 4096 1700000000 1000:1000\n/storage/emulated/0/a.txt\u0000 81a4 12 1700000001 1000:1000\n".toByteArray()
        val entries = ShizukuListing.parse(bytes)
        assertEquals(2, entries.size)
        assertTrue(entries[0].second.isDirectory)
        assertEquals(12L, entries[1].second.size)
        assertEquals("/storage/emulated/0/a.txt", entries[1].first)
    }

    @Test
    fun anEmptyAnswerHasNoEntries() {
        assertTrue(ShizukuListing.parse(ByteArray(0)).isEmpty())
    }
}
