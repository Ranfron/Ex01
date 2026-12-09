// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SearchFilterTest {

    private val now = 1_000_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun entryChangedAgo(ago: Long): Entry = Entry(File("/x/a.txt"), false, 10L, now - ago, Kind.TEXT)

    @Test
    fun aPositiveDayCountKeepsRecentFiles() {
        val filter = SearchFilter(withinDays = 7)
        assertTrue(filter.accept(entryChangedAgo(day), now))
        assertFalse(filter.accept(entryChangedAgo(30 * day), now))
    }

    @Test
    fun aNegativeDayCountKeepsOnlyOlderFiles() {
        val filter = SearchFilter(withinDays = -30)
        assertFalse(filter.accept(entryChangedAgo(day), now))
        assertTrue(filter.accept(entryChangedAgo(60 * day), now))
    }

    @Test
    fun aNegativeDayCountCountsAsAFilterThatIsOn() {
        assertTrue(SearchFilter(withinDays = -365).active)
        assertFalse(SearchFilter.NONE.active)
    }
}
