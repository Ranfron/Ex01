// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePathsTest {

    @Test
    fun childOfJoinsWithOneSlash() {
        assertEquals("/a", RemotePaths.childOf("/", "a"))
        assertEquals("/x/a", RemotePaths.childOf("/x/", "a"))
    }

    @Test
    fun parentOfStopsAtTheTop() {
        assertEquals("/", RemotePaths.parentOf("/a"))
        assertEquals("/x", RemotePaths.parentOf("/x/y"))
    }

    @Test
    fun normalizeGivesAnAbsolutePathWithoutTrailingSlash() {
        assertEquals("/", RemotePaths.normalize(""))
        assertEquals("/a/b", RemotePaths.normalize("a/b/"))
    }

    @Test
    fun unsafeNamesAreRefused() {
        assertTrue(RemotePaths.isSafeName("photo.jpg"))
        assertFalse(RemotePaths.isSafeName(""))
        assertFalse(RemotePaths.isSafeName("."))
        assertFalse(RemotePaths.isSafeName(".."))
        assertFalse(RemotePaths.isSafeName("a/b"))
        assertFalse(RemotePaths.isSafeName("a\\b"))
        assertFalse(RemotePaths.isSafeName("bad\u0001name"))
    }
}
