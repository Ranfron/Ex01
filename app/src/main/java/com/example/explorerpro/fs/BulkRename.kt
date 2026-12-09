// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * New names for many files at once. The pattern may contain {name} (the old name without its
 * extension), {n} or {n:3} (a counter, zero-padded to 3 digits) and {date} (last modified,
 * yyyyMMdd). The extension of a file is always kept.
 */
object BulkRename {

    private val counterToken = Regex("\\{n(?::(\\d+))?\\}")

    fun newNames(files: List<File>, pattern: String, find: String, replace: String, start: Int): List<String> {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        val out = ArrayList<String>(files.size)
        var counter = start
        for (f in files) {
            val isDir = f.isDirectory
            val base = if (isDir) f.name else f.nameWithoutExtension
            val ext = if (isDir) "" else f.extension
            val cleaned = if (find.isNotEmpty()) base.replace(find, replace) else base
            var name = pattern
                .replace("{name}", cleaned)
                .replace("{date}", day.format(Date(f.lastModified())))
            val number = counter
            name = counterToken.replace(name) { m ->
                val width = m.groupValues[1].toIntOrNull() ?: 1
                number.toString().padStart(width, '0')
            }
            counter++
            out.add(if (ext.isEmpty()) name else "$name.$ext")
        }
        return out
    }
}
