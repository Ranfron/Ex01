// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.nio.file.Files
import kotlin.math.abs

/**
 * Compares two folder trees: what is only on one side, what differs, and how many files are the same.
 * Plain file reads and pure comparison, so the unit tests run on the JVM with real temporary folders.
 */
object FolderDiff {

    /** Dates closer than this count as the same: copies can lose a second or two, and some drives round times. */
    const val TIME_TOLERANCE_MS = 2_000L

    /** One file or folder inside a tree. [path] is relative to the tree root, with "/" between names. */
    data class Item(val path: String, val isDir: Boolean, val size: Long, val modified: Long)

    data class Result(
        val onlyLeft: List<String>,
        val onlyRight: List<String>,
        val changed: List<String>,
        val same: Int
    )

    /** Everything under [root]. Links are not followed. The walk stops after [limit] items. */
    fun scan(root: File, limit: Int = 20_000): List<Item> {
        val out = ArrayList<Item>()
        fun walk(dir: File, prefix: String) {
            val children = dir.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                if (out.size >= limit) return
                if (Files.isSymbolicLink(child.toPath())) continue
                val path = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                out.add(Item(path, child.isDirectory, if (child.isDirectory) 0L else child.length(), child.lastModified()))
                if (child.isDirectory) walk(child, path)
            }
        }
        walk(root, "")
        return out
    }

    fun compare(left: List<Item>, right: List<Item>): Result {
        val l = left.associateBy { it.path }
        val r = right.associateBy { it.path }
        val onlyLeft = l.keys.filter { it !in r }.sorted()
        val onlyRight = r.keys.filter { it !in l }.sorted()
        val changed = ArrayList<String>()
        var same = 0
        for ((path, a) in l) {
            val b = r[path] ?: continue
            if (a.isDir && b.isDir) continue // a folder present on both sides is not a difference
            val equal = !a.isDir && !b.isDir && a.size == b.size && abs(a.modified - b.modified) <= TIME_TOLERANCE_MS
            if (equal) same++ else if (a.isDir != b.isDir || !equal) changed.add(path)
        }
        return Result(onlyLeft, onlyRight, changed.sorted(), same)
    }
}
