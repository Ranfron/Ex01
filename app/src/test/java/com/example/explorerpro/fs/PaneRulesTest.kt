// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PaneRulesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aFolderCannotGoIntoItselfOrBelowItself() {
        val a = tmp.newFolder("a")
        val inner = File(a, "inner").also { it.mkdirs() }
        assertTrue(PaneRules.isInsideOrSame(a, a))
        assertTrue(PaneRules.isInsideOrSame(a, inner))
    }

    @Test
    fun aSiblingWithTheSamePrefixIsNotInside() {
        val a = tmp.newFolder("a")
        val ab = tmp.newFolder("ab")
        assertFalse(PaneRules.isInsideOrSame(a, ab))
        assertFalse(PaneRules.isInsideOrSame(ab, a))
    }

    @Test
    fun folderNamesAreChecked() {
        assertTrue(PaneRules.isValidFolderName("Photos"))
        assertTrue(PaneRules.isValidFolderName("  My files  "))
        assertFalse(PaneRules.isValidFolderName(""))
        assertFalse(PaneRules.isValidFolderName("   "))
        assertFalse(PaneRules.isValidFolderName("."))
        assertFalse(PaneRules.isValidFolderName(".."))
        assertFalse(PaneRules.isValidFolderName("a/b"))
        assertFalse(PaneRules.isValidFolderName("a".repeat(256)))
    }
}
