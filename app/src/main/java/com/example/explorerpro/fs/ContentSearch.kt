// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.FileInputStream
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** "Search inside files": finds text files that contain the words typed in the search box. */
object ContentSearch {

    /** Bigger files are skipped: reading them all would make the search crawl. */
    const val MAX_BYTES = 5L * 1024L * 1024L

    private const val SNIPPET = 120

    /** The first line that matched: its number (from 1) and the start of the line. */
    class Hit(val line: Int, val snippet: String)

    /** Plain text: the line contains it (upper / lower case does not matter). "re:..." is a regular expression. */
    fun matcher(query: String): (String) -> Boolean {
        val q = query.trim()
        if (q.startsWith("re:", ignoreCase = true) && q.length > 3) {
            try {
                val p = Pattern.compile(q.substring(3), Pattern.CASE_INSENSITIVE)
                return { line -> p.matcher(line).find() }
            } catch (_: PatternSyntaxException) {
                // a half-typed expression: search for the text itself
            }
        }
        return { line -> line.contains(q, ignoreCase = true) }
    }

    private val notText = setOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.ARCHIVE, Kind.APK, Kind.PDF, Kind.DOC)

    /** A file worth reading: not empty, not too big, and either a known text type or (unknown type) free of binary bytes. */
    fun looksLikeText(f: File): Boolean {
        val size = f.length()
        if (size <= 0L || size > MAX_BYTES) return false
        if (FileKinds.ext(f.name) in FileKinds.textExt) return true
        if (FileKinds.of(f.name, false) in notText) return false
        return try {
            FileInputStream(f).use { input ->
                val buf = ByteArray(1024)
                val n = input.read(buf)
                var odd = 0
                for (i in 0 until maxOf(n, 0)) {
                    val b = buf[i].toInt() and 0xff
                    if (b == 0) return false // a zero byte: a binary file
                    if (b < 9 || (b in 14..31)) odd++
                }
                n > 0 && odd * 100 < n * 5
            }
        } catch (_: Exception) {
            false
        }
    }

    /** The first matching line of the file, or null. */
    fun find(f: File, match: (String) -> Boolean): Hit? {
        try {
            f.bufferedReader(Charsets.UTF_8).use { reader ->
                var number = 0
                while (true) {
                    val line = reader.readLine() ?: return null
                    number++
                    if (match(line)) return Hit(number, line.trim().take(SNIPPET))
                }
            }
        } catch (_: Exception) {
            return null // unreadable: no match
        }
    }
}
