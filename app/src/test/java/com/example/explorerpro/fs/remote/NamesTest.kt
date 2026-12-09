// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesTest {

    @Test
    fun numbersTheNameBeforeItsExtension() {
        assertEquals("photo (2).jpg", Names.numbered("photo.jpg", 2))
    }

    @Test
    fun handlesNamesWithoutAnExtensionAndHiddenFiles() {
        assertEquals("notes (1)", Names.numbered("notes", 1))
        assertEquals(".bashrc (1)", Names.numbered(".bashrc", 1))
    }

    @Test
    fun picksTheFirstFreeName() {
        val taken = mutableSetOf("a.jpg")
        assertEquals("a (1).jpg", Names.firstFree("a.jpg") { it in taken })
        taken += "a (1).jpg"
        assertEquals("a (2).jpg", Names.firstFree("a.jpg") { it in taken })
        assertEquals("free.txt", Names.firstFree("free.txt") { it in taken })
    }
}
