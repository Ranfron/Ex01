// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalLogicTest {

    @Test
    fun cdArgumentsAreRead() {
        assertEquals("/sdcard", TerminalLogic.cdArgument("cd /sdcard"))
        assertEquals("", TerminalLogic.cdArgument("cd"))
        assertEquals("..", TerminalLogic.cdArgument("  cd   ..  "))
        assertNull(TerminalLogic.cdArgument("ls"))
        assertNull(TerminalLogic.cdArgument("cdx"))
    }

    @Test
    fun cdLandsInTheRightFolder() {
        assertEquals("/a", TerminalLogic.resolveCd("/a/b", "..", "/home"))
        assertEquals("/a/c/d", TerminalLogic.resolveCd("/a", "c/./d", "/home"))
        assertEquals("/x", TerminalLogic.resolveCd("/a", "/x/", "/home"))
        assertEquals("/home", TerminalLogic.resolveCd("/a", "", "/home"))
        assertEquals("/home", TerminalLogic.resolveCd("/a", "~", "/home"))
        assertEquals("/", TerminalLogic.resolveCd("/", "..", "/home"))
    }

    @Test
    fun historyGoesBackAndForthAndClearsAtTheEnd() {
        val history = CommandHistory()
        history.add("ls")
        history.add("pwd")
        history.add("pwd")
        assertEquals(2, history.size)
        assertEquals("pwd", history.previous())
        assertEquals("ls", history.previous())
        assertEquals("ls", history.previous())
        assertEquals("pwd", history.next())
        assertEquals("", history.next())
        assertNull(history.next())
    }

    @Test
    fun blankCommandsAreNotRemembered() {
        val history = CommandHistory()
        history.add("   ")
        assertEquals(0, history.size)
        assertNull(history.previous())
    }
}
