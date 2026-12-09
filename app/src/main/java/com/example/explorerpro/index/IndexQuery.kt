// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.index

/**
 * Turns what the person typed into a safe FTS4 MATCH expression. Every word must match, and each word may be a
 * prefix, so typing "rep" finds "report". Characters that FTS would read as syntax are removed. Pure logic, tested.
 */
object IndexQuery {

    private const val MAX_WORDS = 8
    private const val SYNTAX = "\"*():^"

    fun toMatch(input: String): String? {
        val words = input.trim().split(Regex("\\s+"))
            .map { word -> word.filter { c -> c !in SYNTAX && !c.isWhitespace() } }
            .filter { it.isNotEmpty() }
            .take(MAX_WORDS)
        if (words.isEmpty()) return null
        return words.joinToString(" ") { "\"$it*\"" }
    }
}
