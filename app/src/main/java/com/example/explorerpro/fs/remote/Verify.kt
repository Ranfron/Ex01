// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.IOException

/**
 * After a copy, the storage is asked for the file again and its size is compared with what was sent.
 * A copy that cannot be confirmed throws, so the job is retried instead of being reported as done.
 */
object Verify {

    fun written(source: FileSource, path: String, expectedSize: Long) {
        if (expectedSize < 0) return // the size was unknown, so there is nothing to compare
        val name = RemotePaths.normalize(path).substringAfterLast('/')
        val item = source.stat(path) ?: throw IOException("The copy of $name is missing on the connection")
        if (item.size != expectedSize) {
            throw IOException("The copy of $name has ${item.size} bytes, expected $expectedSize")
        }
    }
}
