// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RarTest {

    @Test
    fun rarNamesAreRecognisedInAnyCase() {
        assertTrue(Rar.handles("photos.rar"))
        assertTrue(Rar.handles("PHOTOS.RAR"))
        assertFalse(Rar.handles("photos.zip"))
        assertFalse(Rar.handles("photos.rar.txt"))
    }

    @Test
    fun rarIsBrowsedExtractedAndOpenedLikeOtherArchives() {
        assertTrue(Archives.canBrowse("set.rar"))
        assertTrue(Archives.canExtract("set.rar"))
        assertTrue(Archives.opensOnTap("set.rar"))
    }
}
