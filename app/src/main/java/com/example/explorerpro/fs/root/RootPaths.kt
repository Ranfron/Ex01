// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

/** Pure helpers for root access: shell quoting and the paths that must never be changed. */
object RootPaths {

    /** Partitions where a wrong change can stop the phone from starting, plus the Magisk data folder. */
    private val protectedRoots = listOf("/system", "/vendor", "/product", "/system_ext", "/odm", "/apex", "/boot", "/data/adb")

    /**
     * Wraps [value] in single quotes for the shell. Spaces, quotes and semicolons in a file name then cannot
     * break the command or run something else.
     */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** True for a system path. Whole path segments only: "/systemfoo" is not "/system". */
    fun isProtected(path: String): Boolean {
        val normalized = "/" + path.trim('/')
        return protectedRoots.any { normalized == it || normalized.startsWith("$it/") }
    }
}
