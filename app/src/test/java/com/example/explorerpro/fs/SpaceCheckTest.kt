// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class SpaceCheckTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val entries = listOf(
        Triple("a.txt", false, 100L),
        Triple("d", true, 0L),
        Triple("d/b.txt", false, 400L),
        Triple("d/e/c.txt", false, 1000L),
        Triple("other.bin", false, 5000L)
    )

    @Test
    fun everythingIsCountedWhenNothingIsPicked() {
        assertEquals(6500L, SpaceCheck.unpackedSize(entries, emptyList()))
    }

    @Test
    fun aPickedFolderCountsEverythingUnderIt() {
        assertEquals(1400L, SpaceCheck.unpackedSize(entries, listOf("d")))
        assertEquals(100L, SpaceCheck.unpackedSize(entries, listOf("a.txt")))
        assertEquals(0L, SpaceCheck.unpackedSize(entries, listOf("missing")))
    }

    @Test
    fun aSiblingWithTheSameStartIsNotPicked() {
        val e = listOf(Triple("d/x", false, 10L), Triple("dd/y", false, 20L))
        assertEquals(10L, SpaceCheck.unpackedSize(e, listOf("d")))
    }

    @Test
    fun theMarginIsKept() {
        assertTrue(SpaceCheck.enough(100, 100 + SpaceCheck.MARGIN))
        assertFalse(SpaceCheck.enough(100, 99 + SpaceCheck.MARGIN))
    }

    @Test
    fun anUnknownFreeSpaceRefusesNothing() {
        assertTrue(SpaceCheck.enough(Long.MAX_VALUE / 2, 0))
        assertTrue(SpaceCheck.enough(Long.MAX_VALUE / 2, -1))
    }

    @Test
    fun theMessageSaysHowMuch() {
        val m = SpaceCheck.message(5L * 1024 * 1024 * 1024, 1024L * 1024)
        assertTrue(m, m.startsWith("Not enough free space"))
    }

    @Test
    fun freeSpaceIsFoundForAFolderThatDoesNotExistYet() {
        val missing = File(folder.root, "a/b/c")
        assertTrue(SpaceCheck.freeSpace(missing) > 0)
    }

    @Test
    fun anImpossiblySizedUnpackingIsRefusedBeforeAnythingIsWritten() {
        try {
            SpaceCheck.require(Long.MAX_VALUE / 4, folder.root)
            fail("should have been refused")
        } catch (e: IOException) {
            assertTrue(e.message!!.startsWith("Not enough free space"))
        }
        assertEquals(0, folder.root.list()!!.size)
    }
}
