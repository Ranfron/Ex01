// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellLauncherTest {

    @Test
    fun rootAcceptsOnlyUserIdZero() {
        assertTrue(SuLauncher.acceptsUid(0))
        assertFalse(SuLauncher.acceptsUid(2000))
        assertFalse(SuLauncher.acceptsUid(10123))
    }

    @Test
    fun shizukuAcceptsTheShellUserAndRootButNoAppUser() {
        assertTrue(ShizukuLauncher.acceptsUid(2000))
        assertTrue(ShizukuLauncher.acceptsUid(0))
        assertFalse(ShizukuLauncher.acceptsUid(10123))
        assertFalse(ShizukuLauncher.acceptsUid(-1))
    }
}
