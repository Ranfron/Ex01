// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootPathsTest {

    @Test
    fun quotesSpacesAndApostrophesSoTheShellCannotBeBroken() {
        assertEquals("'/sdcard/My file'", RootPaths.quote("/sdcard/My file"))
        assertEquals("'it'\\''s.txt'", RootPaths.quote("it's.txt"))
        assertEquals("'a; rm -rf /'", RootPaths.quote("a; rm -rf /"))
    }

    @Test
    fun protectsSystemPathsAndOnlyWholeSegments() {
        assertTrue(RootPaths.isProtected("/system/build.prop"))
        assertTrue(RootPaths.isProtected("/vendor"))
        assertTrue(RootPaths.isProtected("/data/adb/magisk"))
        assertFalse(RootPaths.isProtected("/systemfoo/x"))
        assertFalse(RootPaths.isProtected("/sdcard/DCIM"))
        assertFalse(RootPaths.isProtected("/data/data/com.example"))
    }
}
