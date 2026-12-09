// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

/**
 * A change the person can take back for a short while. [run] puts things back and returns true when that worked.
 * [shown] keeps the snackbar from appearing again when the screen comes back.
 */
class UndoOffer(val message: Int, val run: () -> Boolean) {
    var shown = false
}
