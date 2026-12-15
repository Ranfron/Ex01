// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File

/** The two rules of the two-pane screen that can be checked without a screen: where a folder may go, and what it may be called. */
object PaneRules {

    /**
     * True when [dest] is [folder] itself or lies inside it. Copying or moving a folder there would never end, so it is refused.
     * The check is on whole path parts: "/a/ab" is not inside "/a/a".
     */
    fun isInsideOrSame(folder: File, dest: File): Boolean {
        val f = folder.canonicalPath
        val d = dest.canonicalPath
        return d == f || d.startsWith(f + File.separator)
    }

    /** A folder name that can be created: not empty, not "." or "..", with no slash and no NUL. */
    fun isValidFolderName(name: String): Boolean {
        val n = name.trim()
        return n.isNotEmpty() && n != "." && n != ".." && '/' !in n && '\u0000' !in n && n.length <= 255
    }
}
