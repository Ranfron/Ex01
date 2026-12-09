// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedSearchCodecTest {

    @Test
    fun aSearchSurvivesTheRoundTrip() {
        val search = SavedSearch("report", SearchFilter(KindGroup.DOCS, 1L shl 20, -365, true))
        assertEquals(search, SavedSearchCodec.decode(SavedSearchCodec.encode(search)))
    }

    @Test
    fun aQueryWithBarsKeepsEverything() {
        val search = SavedSearch("a|b|c", SearchFilter.NONE)
        assertEquals(search, SavedSearchCodec.decode(SavedSearchCodec.encode(search)))
    }

    @Test
    fun aNewlineInTheQueryBecomesASpace() {
        val search = SavedSearch("a\nb", SearchFilter.NONE)
        assertEquals("a b", SavedSearchCodec.decode(SavedSearchCodec.encode(search))!!.query)
    }

    @Test
    fun brokenLinesAreSkipped() {
        assertNull(SavedSearchCodec.decode("nonsense"))
        val good = SavedSearchCodec.encode(SavedSearch("ok", SearchFilter.NONE))
        assertEquals(1, SavedSearchCodec.decodeAll(listOf("bad", good)).size)
    }
}
