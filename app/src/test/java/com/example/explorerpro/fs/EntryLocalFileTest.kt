// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class EntryLocalFileTest {

    @Test
    fun localFileOrNullIsTheFileForLocalItemsAndNullForGrantedItems() {
        val file = File("/storage/emulated/0/a.txt")
        assertEquals(file, Entry(file, false, 1L, 2L, Kind.TEXT).localFileOrNull)
        val granted = Entry(Source.Saf("content://t", "d", "a.txt"), false, 1L, 2L, Kind.TEXT)
        assertNull(granted.localFileOrNull)
    }
}
