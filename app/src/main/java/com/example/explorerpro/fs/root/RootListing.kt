// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

/** Reads the lines that `stat -c '%F|%s|%Y|%n'` prints. Pure, so it can be unit tested. */
object RootListing {

    /** One parsed line. [modified] is in milliseconds since 1970. */
    data class Line(val path: String, val isDir: Boolean, val size: Long, val modified: Long)

    /** Splits "type|size|seconds|path". The path is the last field, so a '|' inside a name is kept. */
    fun parse(line: String): Line? {
        val parts = line.split('|', limit = 4)
        if (parts.size != 4) return null
        return Line(
            path = parts[3],
            isDir = parts[0].startsWith("directory"),
            size = parts[1].toLongOrNull() ?: 0L,
            modified = (parts[2].toLongOrNull() ?: 0L) * 1000L
        )
    }
}
