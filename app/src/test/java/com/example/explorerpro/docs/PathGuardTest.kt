// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.docs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathGuardTest {

    @Test
    fun theRootItselfAndItsFilesAreInside() {
        assertTrue(PathGuard.isInside("/storage/emulated/0", "/storage/emulated/0"))
        assertTrue(PathGuard.isInside("/storage/emulated/0", "/storage/emulated/0/Download/a.pdf"))
    }

    @Test
    fun aSimilarNameIsNotInside() {
        assertFalse(PathGuard.isInside("/storage/emulated/0", "/storage/emulated/01"))
    }

    @Test
    fun otherPlacesAreNotInside() {
        assertFalse(PathGuard.isInside("/storage/emulated/0", "/data/data/com.example.other"))
    }

    @Test
    fun aTrailingSlashOnTheRootDoesNotChangeTheAnswer() {
        assertTrue(PathGuard.isInside("/storage/emulated/0/", "/storage/emulated/0/x"))
        assertTrue(PathGuard.isInside("/", "/anything"))
    }
}
