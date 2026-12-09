// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class EntrySourceTest {

    private val file = File("/storage/emulated/0/Download/a.pdf")

    @Test
    fun aLocalEntryKeepsItsFileNameAndPath() {
        val entry = Entry(file, false, 10L, 20L, Kind.DOC)
        assertEquals(file, entry.file)
        assertEquals("a.pdf", entry.name)
        assertEquals(file.path, entry.path)
        assertTrue(entry.isLocal)
    }

    @Test
    fun theFileConstructorAndTheSourceConstructorGiveEqualEntries() {
        val fromFile = Entry(file, false, 10L, 20L, Kind.DOC)
        val fromSource = Entry(Source.Local(file), false, 10L, 20L, Kind.DOC)
        assertEquals(fromFile, fromSource)
    }

    @Test
    fun aGrantedFolderEntryHasNoLocalFile() {
        val source = Source.Saf("content://tree/primary%3ADCIM", "primary:DCIM/photo.jpg", "photo.jpg")
        val entry = Entry(source, false, 5L, 6L, Kind.IMAGE)
        assertEquals("photo.jpg", entry.name)
        assertEquals("saf|content://tree/primary%3ADCIM|primary:DCIM/photo.jpg", entry.path)
        assertFalse(entry.isLocal)
        try {
            entry.file
            fail("a granted-folder entry must not give a local file")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Not a local file"))
        }
    }

    @Test
    fun copyKeepsTheSourceAndChangesOnlyWhatIsAsked() {
        val entry = Entry(file, false, 10L, 20L, Kind.DOC)
        val grouped = entry.copy(group = 2)
        assertEquals(entry.source, grouped.source)
        assertEquals(2, grouped.group)
    }
}
