// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyShortcutsTest {

    private fun ctrl(keyCode: Int) = KeyShortcuts.match(keyCode, ctrl = true, shift = false)

    @Test
    fun ctrlLettersMatchTheMenuActions() {
        assertEquals(KeyShortcuts.Shortcut.SELECT_ALL, ctrl(KeyEvent.KEYCODE_A))
        assertEquals(KeyShortcuts.Shortcut.COPY, ctrl(KeyEvent.KEYCODE_C))
        assertEquals(KeyShortcuts.Shortcut.CUT, ctrl(KeyEvent.KEYCODE_X))
        assertEquals(KeyShortcuts.Shortcut.PASTE, ctrl(KeyEvent.KEYCODE_V))
        assertEquals(KeyShortcuts.Shortcut.UNDO, ctrl(KeyEvent.KEYCODE_Z))
        assertEquals(KeyShortcuts.Shortcut.FIND, ctrl(KeyEvent.KEYCODE_F))
        assertEquals(KeyShortcuts.Shortcut.HIDDEN, ctrl(KeyEvent.KEYCODE_H))
        assertEquals(KeyShortcuts.Shortcut.GRID, ctrl(KeyEvent.KEYCODE_G))
        assertEquals(KeyShortcuts.Shortcut.NEW_TAB, ctrl(KeyEvent.KEYCODE_T))
        assertEquals(KeyShortcuts.Shortcut.CLOSE_TAB, ctrl(KeyEvent.KEYCODE_W))
        assertEquals(KeyShortcuts.Shortcut.REFRESH, ctrl(KeyEvent.KEYCODE_R))
    }

    @Test
    fun ctrlNMakesAFileAndCtrlShiftNAFolder() {
        assertEquals(KeyShortcuts.Shortcut.NEW_FILE, KeyShortcuts.match(KeyEvent.KEYCODE_N, ctrl = true, shift = false))
        assertEquals(KeyShortcuts.Shortcut.NEW_FOLDER, KeyShortcuts.match(KeyEvent.KEYCODE_N, ctrl = true, shift = true))
    }

    @Test
    fun lettersWithoutCtrlAreNotShortcuts() {
        assertNull(KeyShortcuts.match(KeyEvent.KEYCODE_A, ctrl = false, shift = false))
        assertNull(KeyShortcuts.match(KeyEvent.KEYCODE_C, ctrl = false, shift = false))
    }

    @Test
    fun functionAndEditKeys() {
        assertEquals(KeyShortcuts.Shortcut.RENAME, KeyShortcuts.match(KeyEvent.KEYCODE_F2, ctrl = false, shift = false))
        assertEquals(KeyShortcuts.Shortcut.REFRESH, KeyShortcuts.match(KeyEvent.KEYCODE_F5, ctrl = false, shift = false))
        assertEquals(KeyShortcuts.Shortcut.DELETE, KeyShortcuts.match(KeyEvent.KEYCODE_FORWARD_DEL, ctrl = false, shift = false))
        assertEquals(KeyShortcuts.Shortcut.UP, KeyShortcuts.match(KeyEvent.KEYCODE_DEL, ctrl = false, shift = false))
        assertEquals(KeyShortcuts.Shortcut.CLEAR, KeyShortcuts.match(KeyEvent.KEYCODE_ESCAPE, ctrl = false, shift = false))
    }
}
