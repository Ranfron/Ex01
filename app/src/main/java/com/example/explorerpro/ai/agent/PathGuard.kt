// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai.agent

import java.io.File

/**
 * Keeps the agent inside the shared storage it was started in. A path that leads out of that folder (with ".." or a link) is
 * refused, and the system folders of other apps are read-only for it.
 */
class PathGuard(private val root: File) {

    private val rootPath: String = root.canonicalPath

    fun resolve(path: String): File {
        val given = path.trim().trimStart('/')
        val file = (if (given.isEmpty()) root else File(root, given)).canonicalFile
        if (file.path != rootPath && !file.path.startsWith(rootPath + File.separator)) {
            throw SecurityException("That path is outside the shared storage")
        }
        return file
    }

    fun writable(file: File): Boolean {
        val rel = file.path.removePrefix(rootPath)
        return !rel.startsWith("/Android/data") && !rel.startsWith("/Android/obb")
    }
}
