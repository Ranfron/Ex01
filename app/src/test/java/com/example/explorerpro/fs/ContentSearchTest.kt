// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ContentSearchTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun file(name: String, text: String): File = File(folder.root, name).also { it.writeText(text) }

    @Test
    fun plainTextIgnoresCaseAndReportsTheLineNumber() {
        val f = file("notes.txt", "first line\nsecond LINE has Needle in it\nthird\n")
        val hit = ContentSearch.find(f, ContentSearch.matcher("needle"))!!
        assertEquals(2, hit.line)
        assertTrue(hit.snippet.contains("Needle"))
    }

    @Test
    fun aRegularExpressionStartsWithRe() {
        val f = file("a.txt", "x\nsecond LINE\nthird\n")
        assertEquals(2, ContentSearch.find(f, ContentSearch.matcher("re:^s\\w+ LINE"))!!.line)
        assertEquals(3, ContentSearch.find(f, ContentSearch.matcher("re:^third$"))!!.line)
    }

    @Test
    fun aHalfTypedExpressionIsSearchedAsPlainText() {
        assertNull(ContentSearch.find(file("a.txt", "abc\n"), ContentSearch.matcher("re:[abc")))
    }

    @Test
    fun noMatchGivesNull() {
        assertNull(ContentSearch.find(file("a.txt", "hello\n"), ContentSearch.matcher("zzz")))
    }

    @Test
    fun aFileWithoutAnExtensionIsReadWhenItLooksLikeText() {
        val f = file("README", "text with needle\n")
        assertTrue(ContentSearch.looksLikeText(f))
        assertNotNull(ContentSearch.find(f, ContentSearch.matcher("needle")))
    }

    @Test
    fun binaryFilesAndPicturesAreSkipped() {
        val bin = File(folder.root, "data.bin").also { it.writeBytes(byteArrayOf(110, 101, 101, 100, 0, 1, 2, 3)) }
        assertFalse(ContentSearch.looksLikeText(bin))
        assertFalse(ContentSearch.looksLikeText(file("p.jpg", "needle")))
    }

    @Test
    fun emptyAndOversizedFilesAreSkipped() {
        assertFalse(ContentSearch.looksLikeText(file("empty.txt", "")))
        val big = File(folder.root, "big.txt")
        big.outputStream().use { out -> repeat(6) { out.write(ByteArray(1_000_000) { 'a'.code.toByte() }) } }
        assertFalse(ContentSearch.looksLikeText(big))
    }

    @Test
    fun unicodeAndLongLines() {
        val u = file("u.md", "hello\nनमस्ते दुनिया 名前\n")
        assertEquals(2, ContentSearch.find(u, ContentSearch.matcher("दुनिया"))!!.line)
        val long = file("long.txt", "x".repeat(5000) + "needle")
        assertTrue(ContentSearch.find(long, ContentSearch.matcher("needle"))!!.snippet.length <= 120)
    }

    @Test
    fun anUnreadableFileGivesNullInsteadOfAnError() {
        assertNull(ContentSearch.find(File(folder.root, "missing.txt"), ContentSearch.matcher("x")))
    }

    @Test
    fun theContentSwitchAloneIsNotAFileCondition() {
        val filter = SearchFilter(inContent = true)
        assertTrue(filter.anything)
        assertFalse(filter.active)
        assertFalse(SearchFilter.NONE.anything)
    }
}
