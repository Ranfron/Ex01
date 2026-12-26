// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One item of a batch. [isDirectory] keeps the whole name: a folder "Photos.v2" has no extension. */
data class BatchSource(
    val originalName: String,
    val modifiedMillis: Long?,
    val sizeBytes: Long,
    val isDirectory: Boolean = false,
)

data class BatchOptions(
    val pattern: String,
    val replaceText: String = "",
    val replacementText: String = "",
    val regexReplacement: Boolean = false,
    val startNumber: Long = 1,
)

data class BatchRow(val sourceIndex: Int, val originalName: String, val targetName: String, val error: String? = null) {
    val isChanged: Boolean get() = error == null && originalName != targetName
}

data class BatchPlan(val rows: List<BatchRow>, val globalError: String? = null) {
    val isValid: Boolean get() = globalError == null && rows.isNotEmpty() && rows.none { it.error != null }
    val changedCount: Int get() = rows.count(BatchRow::isChanged)
}

/**
 * Turns a pattern into new names for a whole batch and says which names cannot be used (empty, invalid, the same
 * twice, or already taken in the folder). Tokens: # = counter (as many digits as there are #), %n name without
 * extension, %N name with extension, %E extension with its dot, %D date yyyy-MM-dd, %B date yyyyMMdd, %T time
 * HH-mm-ss, %S size in bytes, %% a percent sign. Names are compared without caring about upper and lower case.
 */
object BatchRenameEngine {

    private val compoundExtensions = listOf(
        ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tar.lz", ".tar.lzma", ".user.js", ".min.js", ".min.css"
    )

    fun plan(sources: List<BatchSource>, options: BatchOptions, existingNames: Collection<String> = emptyList()): BatchPlan {
        if (options.pattern.isBlank()) return BatchPlan(emptyList(), "Pattern cannot be empty")
        if (options.startNumber < 0) return BatchPlan(emptyList(), "Starting number cannot be negative")
        val regex: Regex? = if (options.regexReplacement && options.replaceText.isNotEmpty()) {
            try {
                Regex(options.replaceText)
            } catch (e: IllegalArgumentException) {
                return BatchPlan(emptyList(), "Invalid regular expression: ${e.message}")
            }
        } else {
            null
        }
        val sourceKeys = sources.map { collisionKey(it.originalName) }.toSet()
        val taken = existingNames.map(::collisionKey).filterNot(sourceKeys::contains).toSet()
        val rows = sources.mapIndexed { i, s -> buildRow(i, s, options, regex) }.toMutableList()

        val groups = rows.filter { it.error == null }.groupBy { collisionKey(it.targetName) }
        for (group in groups.values) {
            if (group.size > 1) for (row in group) rows[row.sourceIndex] = row.copy(error = "Duplicate resulting name")
        }
        for (i in rows.indices) {
            val row = rows[i]
            if (row.error == null && collisionKey(row.targetName) in taken) {
                rows[i] = row.copy(error = "A file with this name already exists")
            }
        }
        return BatchPlan(rows)
    }

    private fun buildRow(index: Int, source: BatchSource, options: BatchOptions, regex: Regex?): BatchRow {
        val (base, ext) = if (source.isDirectory) source.originalName to "" else splitName(source.originalName)
        val changed = when {
            options.replaceText.isEmpty() -> base
            regex != null -> regex.replace(base, options.replacementText)
            else -> base.replace(options.replaceText, options.replacementText)
        }
        val target = render(options.pattern, changed, ext, source, options.startNumber + index)
        val error = when {
            target.isBlank() -> "Resulting name is empty"
            target == "." || target == ".." -> "Invalid filename"
            target.any { it == '/' || it == '\u0000' } -> "Filename contains an invalid character"
            target.length > 255 -> "Filename is longer than 255 characters"
            else -> null
        }
        return BatchRow(index, source.originalName, target, error)
    }

    private fun render(pattern: String, base: String, ext: String, source: BatchSource, number: Long): String {
        val out = StringBuilder(pattern.length + base.length)
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '#') {
                val start = i
                while (i < pattern.length && pattern[i] == '#') i++
                out.append(number.toString().padStart(i - start, '0'))
            } else if (c == '%' && i + 1 < pattern.length) {
                when (val token = pattern[i + 1]) {
                    '%' -> out.append('%')
                    'n' -> out.append(base)
                    'N' -> out.append(base).append(ext)
                    'E' -> out.append(ext)
                    'D' -> out.append(date(source.modifiedMillis, "yyyy-MM-dd"))
                    'B' -> out.append(date(source.modifiedMillis, "yyyyMMdd"))
                    'T' -> out.append(date(source.modifiedMillis, "HH-mm-ss"))
                    'S' -> out.append(source.sizeBytes)
                    else -> out.append('%').append(token)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** Base name and extension with its dot (".jpg"); known double extensions such as ".tar.gz" stay together. */
    internal fun splitName(name: String): Pair<String, String> {
        val lower = name.lowercase(Locale.ROOT)
        val compound = compoundExtensions.firstOrNull { lower.endsWith(it) && name.length > it.length }
        if (compound != null) return name.dropLast(compound.length) to name.takeLast(compound.length)
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
    }

    internal fun collisionKey(name: String): String = name.lowercase(Locale.ROOT)

    private fun date(millis: Long?, pattern: String): String {
        if (millis == null) return ""
        return SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getDefault() }.format(Date(millis))
    }
}
