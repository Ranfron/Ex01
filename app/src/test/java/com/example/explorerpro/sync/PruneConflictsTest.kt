// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PruneConflictsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun removesOnlyTheConflictFoldersThatAreOld() {
        val root = tmp.newFolder("phone")
        val conflicts = File(root, SyncRunner.CONFLICTS_DIR)
        val old = File(conflicts, "20200101-000000").apply {
            mkdirs()
            File(this, "a.txt").writeText("older copy")
        }
        val recent = File(conflicts, "20991231-000000").apply { mkdirs() }
        val now = System.currentTimeMillis()
        old.setLastModified(now - 40L * 86_400_000L)
        recent.setLastModified(now)

        val removed = SyncRunner.pruneConflicts(root, days = 30L, now = now)

        assertEquals(1, removed)
        assertFalse(old.exists())
        assertTrue(recent.exists())
    }
}
