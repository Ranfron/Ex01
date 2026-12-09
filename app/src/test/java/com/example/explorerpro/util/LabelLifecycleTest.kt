// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelLifecycleTest {

    @Test
    fun aRenamedFileTakesItsLabel() {
        assertEquals(setOf("1|/b"), LabelRules.migrate(setOf("1|/a"), "/a", "/b"))
    }

    @Test
    fun aRenamedFolderMovesTheLabelsInsideIt() {
        assertEquals(setOf("2|/new/x.txt"), LabelRules.migrate(setOf("2|/dir/x.txt"), "/dir", "/new"))
    }

    @Test
    fun anUnrelatedPathIsLeftAlone() {
        assertEquals(setOf("3|/other"), LabelRules.migrate(setOf("3|/other"), "/a", "/b"))
    }

    @Test
    fun aSimilarPrefixIsNotTheSameFolder() {
        assertEquals(setOf("4|/dir2/x"), LabelRules.migrate(setOf("4|/dir2/x"), "/dir", "/new"))
    }

    @Test
    fun purgeDropsLabelsWhoseFileIsGone() {
        assertEquals(setOf("1|/a"), LabelRules.purge(setOf("1|/a", "2|/gone")) { it == "/a" })
    }

    @Test
    fun purgeDropsBrokenEntries() {
        assertTrue(LabelRules.purge(setOf("junk")) { true }.isEmpty())
    }
}
