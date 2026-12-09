// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumsTest {

    private val sha256OfEmpty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    @Test
    fun theAlgorithmFollowsTheLength() {
        assertEquals("MD5", Checksums.algorithmFor("a".repeat(32)))
        assertEquals("SHA-1", Checksums.algorithmFor("a".repeat(40)))
        assertEquals("SHA-256", Checksums.algorithmFor("a".repeat(64)))
        assertEquals("SHA-512", Checksums.algorithmFor("a".repeat(128)))
        assertNull(Checksums.algorithmFor("a".repeat(10)))
    }

    @Test
    fun twoSpacesAndAnAsteriskBothWork() {
        val sums = Checksums.parse("$sha256OfEmpty  a.iso\n$sha256OfEmpty *b.iso")
        assertEquals(mapOf("a.iso" to sha256OfEmpty, "b.iso" to sha256OfEmpty), sums)
    }

    @Test
    fun aBareHashBelongsToTheFileNextToIt() {
        assertEquals(mapOf("" to sha256OfEmpty), Checksums.parse(sha256OfEmpty))
        assertEquals(sha256OfEmpty, Checksums.expectedFor("x.iso", sha256OfEmpty))
    }

    @Test
    fun commentsAndBrokenLinesAreSkipped() {
        val sums = Checksums.parse("# made by a tool\nnot a sum\n\n$sha256OfEmpty  ok.bin")
        assertEquals(setOf("ok.bin"), sums.keys)
    }

    @Test
    fun upperCaseHashesAreKeptInLowerCase() {
        assertEquals(sha256OfEmpty, Checksums.parse("${sha256OfEmpty.uppercase()}  f")["f"])
    }

    @Test
    fun theUsualSidecarAndSummaryNamesAreLookedFor() {
        val names = Checksums.candidatesFor("x.iso")
        assertTrue(names.contains("x.iso.sha256"))
        assertTrue(names.contains("SHA256SUMS"))
    }

    @Test
    fun matchingIgnoresCase() {
        assertTrue(Checksums.matches("ABC", "abc"))
        assertFalse(Checksums.matches("abc", "abd"))
    }
}
