// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionFramesTest {

    private val nonce = "abc123"

    @Test
    fun returnsOutputAndExitCodeWhenTheMarkerArrives() {
        val lines = listOf("first", "second", "", "__EP_abc123__0")
        assertEquals("first\nsecond" to 0, SessionFrames.parse(lines, nonce))
    }

    @Test
    fun keepsOutputThatDidNotEndWithANewline() {
        assertEquals("partial" to 0, SessionFrames.parse(listOf("partial", "__EP_abc123__0"), nonce))
    }

    @Test
    fun readsTheExitCodeOfAFailure() {
        assertEquals("" to 2, SessionFrames.parse(listOf("__EP_abc123__2"), nonce))
    }

    @Test
    fun waitsWhileTheMarkerIsStillMissing() {
        assertNull(SessionFrames.parse(listOf("still running"), nonce))
    }

    @Test
    fun ignoresMarkersThatBelongToAnotherCommand() {
        assertNull(SessionFrames.parse(listOf("__EP_other__0"), nonce))
    }
}
