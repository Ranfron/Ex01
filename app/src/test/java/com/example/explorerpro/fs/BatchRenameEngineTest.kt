// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BatchRenameEngineTest {

    private fun names(plan: BatchPlan) = plan.rows.map { it.targetName }

    @Test
    fun countersKeepTheExtension() {
        val plan = BatchRenameEngine.plan(
            listOf(BatchSource("a.jpg", null, 1), BatchSource("b.jpg", null, 1)),
            BatchOptions("%n (##)%E")
        )
        assertEquals(listOf("a (01).jpg", "b (02).jpg"), names(plan))
        assertTrue(plan.isValid)
    }

    @Test
    fun doubleExtensionsStayTogether() {
        val plan = BatchRenameEngine.plan(listOf(BatchSource("archive.tar.gz", null, 1)), BatchOptions("%n-copy%E"))
        assertEquals("archive-copy.tar.gz", names(plan).single())
    }

    @Test
    fun aSameNameTwiceIsAnError() {
        val plan = BatchRenameEngine.plan(
            listOf(BatchSource("a.jpg", null, 1), BatchSource("b.jpg", null, 1)),
            BatchOptions("photo%E")
        )
        assertEquals(listOf("Duplicate resulting name", "Duplicate resulting name"), plan.rows.map { it.error })
        assertFalse(plan.isValid)
    }

    @Test
    fun aNameAlreadyInTheFolderIsAnError() {
        val plan = BatchRenameEngine.plan(listOf(BatchSource("a.jpg", null, 1)), BatchOptions("B%E"), listOf("b.JPG"))
        assertEquals("A file with this name already exists", plan.rows.single().error)
    }

    @Test
    fun aFolderKeepsItsWholeName() {
        val plan = BatchRenameEngine.plan(listOf(BatchSource("Photos.v2", null, 0, isDirectory = true)), BatchOptions("%n"))
        assertEquals("Photos.v2", names(plan).single())
    }

    @Test
    fun sizeAndRegexReplacement() {
        val plan = BatchRenameEngine.plan(
            listOf(BatchSource("IMG_0042.jpg", null, 1234)),
            BatchOptions("%n-%S%E", replaceText = "IMG_(\\d+)", replacementText = "P$1", regexReplacement = true)
        )
        assertEquals("P0042-1234.jpg", names(plan).single())
    }

    @Test
    fun aBlankPatternStopsEverything() {
        assertEquals("Pattern cannot be empty", BatchRenameEngine.plan(listOf(BatchSource("a", null, 0)), BatchOptions(" ")).globalError)
    }

    @Test
    fun legacyPatternsStillWork() {
        assertEquals("%n-###", BulkRename.translate("{name}-{n:3}"))
        assertEquals("%B", BulkRename.translate("{date}"))
        assertEquals("100%%", BulkRename.translate("100%"))
        assertEquals("a-1.jpg", BulkRename.newNames(listOf(File("/no/such/folder/a.jpg")), "{name}-{n}", "", "", 1).single())
        assertEquals("Pic_1.jpg", BulkRename.newNames(listOf(File("/no/such/folder/IMG_1.jpg")), "{name}", "IMG_", "Pic_", 1).single())
    }
}
