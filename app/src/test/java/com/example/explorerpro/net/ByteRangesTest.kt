// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ByteRangesTest {

    private fun span(header: String?, size: Long): Pair<Long, Long>? {
        val r = ByteRanges.parse(header, size)
        return if (r is ByteRanges.Parsed.Span) r.start to r.end else null
    }

    @Test
    fun aMissingOrOtherRangeMeansTheWholeFile() {
        assertTrue(ByteRanges.parse(null, 1000) is ByteRanges.Parsed.Whole)
        assertTrue(ByteRanges.parse("items=1-2", 1000) is ByteRanges.Parsed.Whole)
    }

    @Test
    fun explicitSpansAreClamped() {
        assertEquals(0L to 99L, span("bytes=0-99", 1000))
        assertEquals(500L to 999L, span("bytes=500-", 1000))
        assertEquals(0L to 999L, span("bytes=0-5000", 1000))
        assertEquals(900L to 999L, span("bytes=-100", 1000))
    }

    @Test
    fun onlyTheFirstOfSeveralRangesIsServed() {
        assertEquals(0L to 99L, span("bytes=0-99,200-299", 1000))
    }

    @Test
    fun badRangesAreUnsatisfiable() {
        assertTrue(ByteRanges.parse("bytes=2000-", 1000) is ByteRanges.Parsed.Unsatisfiable)
        assertTrue(ByteRanges.parse("bytes=10-5", 1000) is ByteRanges.Parsed.Unsatisfiable)
        assertTrue(ByteRanges.parse("bytes=0-9", 0) is ByteRanges.Parsed.Unsatisfiable)
    }
}
