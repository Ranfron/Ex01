// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.view.KeyEvent

/**
 * Keyboard shortcuts of the main screen, for a hardware keyboard (Chromebook, tablet, desktop mode, Bluetooth keyboard).
 * This is only the mapping from a key to an action; MainActivity runs the action through the same code as the menu.
 */
object KeyShortcuts {

    enum class Shortcut {
        SELECT_ALL, COPY, CUT, PASTE, UNDO, FIND, HIDDEN, GRID, NEW_TAB, CLOSE_TAB,
        NEW_FILE, NEW_FOLDER, RENAME, DELETE, REFRESH, UP, CLEAR
    }

    /**
     * The shortcut for this key press, or null. Ctrl+N makes a new file and Ctrl+Shift+N a new folder.
     * Backspace goes up one folder, Forward Delete (Fn+Backspace) deletes the selection, Escape clears it.
     */
    fun match(keyCode: Int, ctrl: Boolean, shift: Boolean): Shortcut? {
        if (ctrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_A -> Shortcut.SELECT_ALL
                KeyEvent.KEYCODE_C -> Shortcut.COPY
                KeyEvent.KEYCODE_X -> Shortcut.CUT
                KeyEvent.KEYCODE_V -> Shortcut.PASTE
                KeyEvent.KEYCODE_Z -> Shortcut.UNDO
                KeyEvent.KEYCODE_F -> Shortcut.FIND
                KeyEvent.KEYCODE_H -> Shortcut.HIDDEN
                KeyEvent.KEYCODE_G -> Shortcut.GRID
                KeyEvent.KEYCODE_T -> Shortcut.NEW_TAB
                KeyEvent.KEYCODE_W -> Shortcut.CLOSE_TAB
                KeyEvent.KEYCODE_R -> Shortcut.REFRESH
                KeyEvent.KEYCODE_N -> if (shift) Shortcut.NEW_FOLDER else Shortcut.NEW_FILE
                else -> null
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_F2 -> Shortcut.RENAME
            KeyEvent.KEYCODE_F5 -> Shortcut.REFRESH
            KeyEvent.KEYCODE_FORWARD_DEL -> Shortcut.DELETE
            KeyEvent.KEYCODE_DEL -> Shortcut.UP
            KeyEvent.KEYCODE_ESCAPE -> Shortcut.CLEAR
            else -> null
        }
    }
}
