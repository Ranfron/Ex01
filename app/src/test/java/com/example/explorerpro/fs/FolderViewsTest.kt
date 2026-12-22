// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderViewsTest {

    @Test
    fun aViewSurvivesBeingSavedAndRead() {
        val map = LinkedHashMap<String, FolderView>()
        FolderViews.put(map, "/storage/emulated/0/DCIM", FolderView(SortBy.DATE, true, true))
        FolderViews.put(map, "/storage/emulated/0/Download", FolderView(SortBy.SIZE, false, false))
        val back = FolderViews.parse(FolderViews.serialize(map))
        assertEquals(map, back)
        assertEquals(FolderView(SortBy.DATE, true, true), back["/storage/emulated/0/DCIM"])
    }

    @Test
    fun theViewIsWrittenShortly() {
        assertEquals("2,1,0", FolderViews.encode(FolderView(SortBy.DATE, true, false)))
        assertEquals("0,0,0", FolderViews.encode(FolderView(SortBy.NAME, false, false)))
        assertEquals("3,0,1", FolderViews.encode(FolderView(SortBy.TYPE, false, true)))
    }

    @Test
    fun unreadableViewsAreRefused() {
        assertNull(FolderViews.decode(""))
        assertNull(FolderViews.decode("1,0"))
        assertNull(FolderViews.decode("1,0,1,1"))
        assertNull(FolderViews.decode("x,0,1"))
        assertNull(FolderViews.decode("9,0,1")) // no such sort order
        assertNull(FolderViews.decode("-1,0,1"))
        assertNull(FolderViews.decode("1,a,1"))
    }

    @Test
    fun badLinesAreSkippedAndTheRestIsKept() {
        val text = "/a\t1,1,0\nno tab here\n/b\tgarbage\n\t1,1,1\n/c\t\n/d\t0,0,1"
        val map = FolderViews.parse(text)
        assertEquals(listOf("/a", "/d"), map.keys.toList())
        assertEquals(FolderView(SortBy.SIZE, true, false), map["/a"])
    }

    @Test
    fun theNewestFolderIsKeptAndTheOldestForgotten() {
        val map = LinkedHashMap<String, FolderView>()
        val v = FolderView(SortBy.NAME, false, false)
        for (i in 1..5) FolderViews.put(map, "/f$i", v, max = 3)
        assertEquals(listOf("/f3", "/f4", "/f5"), map.keys.toList())
        FolderViews.put(map, "/f3", FolderView(SortBy.TYPE, true, true), max = 3) // changed again: it becomes the newest
        assertEquals(listOf("/f4", "/f5", "/f3"), map.keys.toList())
        assertEquals(SortBy.TYPE, map["/f3"]?.sortBy)
    }

    @Test
    fun pathsThatCannotBeStoredAreIgnored() {
        val map = LinkedHashMap<String, FolderView>()
        val v = FolderView(SortBy.NAME, false, false)
        FolderViews.put(map, "", v)
        FolderViews.put(map, "/a\tb", v)
        FolderViews.put(map, "/a\nb", v)
        assertTrue(map.isEmpty())
    }

    @Test
    fun namesWithSpacesAndNonLatinLettersRoundTrip() {
        val map = LinkedHashMap<String, FolderView>()
        FolderViews.put(map, "/storage/emulated/0/मेरी फ़ाइलें/My Photos 2026", FolderView(SortBy.SIZE, true, true))
        assertEquals(map, FolderViews.parse(FolderViews.serialize(map)))
    }
}
