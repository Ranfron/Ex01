// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** A search that was saved: the words typed and the filter that was on. */
data class SavedSearch(val query: String, val filter: SearchFilter)

/**
 * One saved search as one text line: "group|minSize|withinDays|inContent|query". The query is last, so a "|" inside it
 * is kept; a newline in it becomes a space. Pure logic, unit tested.
 */
object SavedSearchCodec {

    fun encode(search: SavedSearch): String {
        val f = search.filter
        return listOf(
            f.group.name,
            f.minSize,
            f.withinDays,
            if (f.inContent) 1 else 0,
            search.query.replace('\n', ' ')
        ).joinToString("|")
    }

    fun decode(line: String): SavedSearch? {
        val parts = line.split("|", limit = 5)
        if (parts.size != 5) return null
        val group = KindGroup.entries.firstOrNull { it.name == parts[0] } ?: return null
        val minSize = parts[1].toLongOrNull() ?: return null
        val withinDays = parts[2].toIntOrNull() ?: return null
        val inContent = when (parts[3]) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        return SavedSearch(parts[4], SearchFilter(group, minSize, withinDays, inContent))
    }

    fun encodeAll(list: List<SavedSearch>): List<String> = list.map { encode(it) }

    fun decodeAll(lines: List<String>): List<SavedSearch> = lines.mapNotNull { decode(it) }
}
