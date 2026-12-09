// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.index

import java.io.File
import java.nio.file.Files

/** Lists the files and folders under a root for the index. Plain file reads, unit tested on real folders. */
object IndexWalk {

    /**
     * Everything under [root], folders expanded depth first. Hidden names and links are skipped, and the contents of a
     * folder whose name [skipFolder] accepts are not listed. Stops after [limit] items.
     */
    fun walk(root: File, limit: Int, skipFolder: (String) -> Boolean = { false }): List<File> {
        val out = ArrayList<File>()
        val folders = ArrayDeque<File>()
        folders.addLast(root)
        while (folders.isNotEmpty() && out.size < limit) {
            val dir = folders.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children.sortedBy { it.name }) {
                if (out.size >= limit) break
                if (child.name.startsWith(".")) continue
                if (Files.isSymbolicLink(child.toPath())) continue
                out.add(child)
                if (child.isDirectory && !skipFolder(child.name)) folders.addLast(child)
            }
        }
        return out
    }
}
