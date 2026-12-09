// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/** Line and column arithmetic for the editor (lines and columns count from 1). */
object TextLines {

    /** The offset where [line] starts. Past the last line it is the start of the last line. */
    fun offsetOfLine(text: CharSequence?, line: Int): Int {
        if (text == null || line <= 1) return 0
        var current = 1
        var lastStart = 0
        for (i in text.indices) {
            if (text[i] == '\n') {
                current++
                lastStart = i + 1
                if (current == line) return lastStart
            }
        }
        return lastStart
    }

    /** Line and column of an offset in the text. */
    fun lineColumn(text: CharSequence, offset: Int): Pair<Int, Int> {
        val end = offset.coerceIn(0, text.length)
        var line = 1
        var lineStart = 0
        for (i in 0 until end) {
            if (text[i] == '\n') {
                line++
                lineStart = i + 1
            }
        }
        return line to (end - lineStart + 1)
    }

    fun lineCount(text: CharSequence): Int {
        var n = 1
        for (i in text.indices) if (text[i] == '\n') n++
        return n
    }
}
