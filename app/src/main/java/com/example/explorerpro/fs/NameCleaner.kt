// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.example.explorerpro.fs.remote.Names
import java.io.File

/**
 * Makes file names tidy: characters that break sharing or scripts become "-", runs of spaces become "_", and the
 * extension is lowercase. Letters of every language are kept. Pure logic, unit tested.
 */
object NameCleaner {

    private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val SPACES = Regex("\\s+")
    private val REPEATS = Regex("([-_])\\1+")
    private const val MAX_EXTENSION = 10

    /** The tidy version of one name. Folder names keep every dot, because a dot in a folder name is not an extension. */
    fun clean(name: String, isDir: Boolean = false): String {
        val dot = name.lastIndexOf('.')
        val hasExtension = !isDir && dot > 0 && name.length - dot - 1 in 1..MAX_EXTENSION &&
            !name.substring(dot + 1).contains(' ')
        val base = if (hasExtension) name.substring(0, dot) else name
        val cleanBase = tidy(base)
        if (cleanBase.isEmpty()) return name
        return if (hasExtension) "$cleanBase.${name.substring(dot + 1).lowercase()}" else cleanBase
    }

    private fun tidy(base: String): String {
        val safe = UNSAFE.replace(base, "-")
        val spaced = SPACES.replace(safe.trim(), "_")
        return REPEATS.replace(spaced, "$1").trim('-', '_', '.', ' ')
    }

    /** The renames for the files whose names are not tidy yet. A name that is already taken gets a number, like copies do. */
    fun plan(files: List<File>): List<Pair<File, String>> {
        val taken = HashMap<File, MutableSet<String>>()
        val out = ArrayList<Pair<File, String>>()
        for (file in files) {
            val folder = file.parentFile ?: continue
            val cleaned = clean(file.name, file.isDirectory)
            if (cleaned == file.name) continue
            val names = taken.getOrPut(folder) { folder.list()?.toMutableSet() ?: mutableSetOf() }
            names.remove(file.name)
            val target = Names.firstFree(cleaned) { it in names }
            names.add(target)
            out.add(file to target)
        }
        return out
    }
}
