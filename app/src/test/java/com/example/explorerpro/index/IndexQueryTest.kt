// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.index

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexQueryTest {

    @Test
    fun eachWordBecomesAQuotedPrefix() {
        assertEquals("\"Hello*\" \"World*\"", IndexQuery.toMatch("  Hello   World "))
    }

    @Test
    fun emptyInputGivesNothingToSearch() {
        assertNull(IndexQuery.toMatch("   "))
    }

    @Test
    fun syntaxCharactersAreRemovedSoTheQueryCannotBreak() {
        assertEquals("\"ab*\"", IndexQuery.toMatch("a\"b*"))
    }

    @Test
    fun atMostEightWordsAreUsed() {
        val query = IndexQuery.toMatch((1..10).joinToString(" ") { "w$it" })!!
        assertEquals(8, query.split(" ").size)
    }

    @Test
    fun wordsWithVowelSignsKeepTheirLetters() {
        val query = IndexQuery.toMatch("फ़ाइल")
        assertNotNull(query)
        assertTrue(query!!.contains("ाइल"))
    }
}
