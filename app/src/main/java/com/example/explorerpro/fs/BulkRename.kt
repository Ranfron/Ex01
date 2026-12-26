// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File

/**
 * The bulk rename of a selection. The old pattern words keep working: {name}, {date}, {n} and {n:3}. Newer patterns
 * use the tokens of [BatchRenameEngine]. The extension is kept unless the pattern places it itself.
 */
object BulkRename {

    fun newNames(files: List<File>, pattern: String, find: String, replace: String, start: Int): List<String> {
        if (files.isEmpty()) return emptyList()
        val original = files.map { it.name }
        val sources = files.map {
            BatchSource(it.name, it.lastModified().takeIf { t -> t > 0L }, if (it.isFile) it.length() else 0L, it.isDirectory)
        }
        val existing = files.mapNotNull { it.parentFile }.distinct().flatMap { it.list()?.toList().orEmpty() }
        val options = BatchOptions(withExtension(translate(pattern)), find, replace, false, start.toLong())
        val plan = BatchRenameEngine.plan(sources, options, existing)
        if (plan.globalError != null || plan.rows.size != files.size) return original
        return plan.rows.map { if (it.error == null) it.targetName else it.originalName }
    }

    /** Old words to engine tokens: {name} is %n, {date} is %B, {n:3} is ### and {n} is #. A literal % is doubled. */
    internal fun translate(pattern: String): String {
        val counted = Regex("""\{n:(\d+)\}""").replace(pattern.replace("%", "%%")) { m ->
            "#".repeat(m.groupValues[1].toIntOrNull()?.coerceIn(1, 20) ?: 1)
        }
        return counted.replace("{name}", "%n").replace("{date}", "%B").replace("{n}", "#")
    }

    private fun withExtension(pattern: String): String =
        if (pattern.contains("%N") || pattern.contains("%E")) pattern else pattern + "%E"
}
