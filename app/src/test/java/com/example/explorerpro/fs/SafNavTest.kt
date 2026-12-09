// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SafNavTest {

    private val tree = "content://tree/primary"
    private val root = Location.Saf(tree, "root", "Pictures", emptyList())

    @Test
    fun theTopFolderHasNoParent() {
        assertNull(SafNav.parentOf(root))
    }

    @Test
    fun aChildsParentIsTheFolderItWasOpenedFrom() {
        val child = SafNav.childOf(root, "photos", "2024")
        assertEquals(listOf("root" to "Pictures"), child.trail)
        assertEquals(root, SafNav.parentOf(child))
    }

    @Test
    fun aDeeperFolderKeepsTheWholeTrail() {
        val child = SafNav.childOf(root, "photos", "2024")
        val grand = SafNav.childOf(child, "trip", "Goa")
        assertEquals(listOf("root" to "Pictures", "photos" to "2024"), grand.trail)
        assertEquals(child, SafNav.parentOf(grand))
    }
}
