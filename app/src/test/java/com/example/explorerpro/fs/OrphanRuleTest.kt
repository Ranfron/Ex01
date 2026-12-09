// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrphanRuleTest {

    @Test
    fun anOldPartialFileIsAnOrphan() {
        assertTrue(OrphanRule.isOrphan(".partial-a.bin", 1_000L, 1_000L + OrphanRule.MAX_AGE_MS + 1))
    }

    @Test
    fun aFreshPartialFileIsNotAnOrphan() {
        assertFalse(OrphanRule.isOrphan(".partial-a.bin", 1_000L, 1_000L + 1_000L))
    }

    @Test
    fun otherFilesAreNeverOrphans() {
        assertFalse(OrphanRule.isOrphan("a.txt", 1L, 1L + OrphanRule.MAX_AGE_MS * 10))
    }

    @Test
    fun aFileWithUnknownTimeIsNotAnOrphan() {
        assertFalse(OrphanRule.isOrphan(".partial-a.bin", 0L, 10_000_000_000_000L))
    }
}
