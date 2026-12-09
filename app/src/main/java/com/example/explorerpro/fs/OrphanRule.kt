// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/**
 * Leftover partial files from a copy that was killed. A fresh partial may belong to a copy that is still running,
 * so only old ones count. A file whose time is unknown (0) is never treated as an orphan. Pure logic, unit tested.
 */
object OrphanRule {
    const val PREFIX = ".partial-"
    const val MAX_AGE_MS = 60L * 60L * 1000L

    fun isOrphan(name: String, modified: Long, now: Long): Boolean =
        name.startsWith(PREFIX) && modified > 0L && now - modified > MAX_AGE_MS
}
