// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

/**
 * Where the reader stopped in each file (the page and zoom of a PDF, the scroll place of a text), so that opening it again
 * continues there. The places of the last [MAX] files are kept, the oldest one makes room for a new one. Kept as one text of
 * lines `path TAB value`, so it fits in a single preference. Pure: the text in, the text out.
 */
object ReadingMemory {

    const val MAX = 200

    fun parse(text: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in text.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab == line.length - 1) continue
            map[line.substring(0, tab)] = line.substring(tab + 1)
        }
        return map
    }

    fun serialize(map: Map<String, String>): String = map.entries.joinToString("\n") { it.key + "\t" + it.value }

    /** Notes the place of [key]; it becomes the newest entry. A name with a tab or a line break in it is not stored. */
    fun put(map: LinkedHashMap<String, String>, key: String, value: String, max: Int = MAX) {
        if (key.isEmpty() || value.isEmpty() || '\t' in key || '\n' in key || '\n' in value) return
        map.remove(key)
        map[key] = value
        while (map.size > max) map.remove(map.keys.first())
    }

    /** The numbers of a stored place, "12;2.5;0.25" -> [12, 2.5, 0.25]; an unreadable part is 0. */
    fun numbers(value: String?): List<Float> =
        if (value.isNullOrEmpty()) emptyList() else value.split(';').map { it.toFloatOrNull() ?: 0f }

    fun encode(vararg numbers: Float): String = numbers.joinToString(";") { trim(it) }

    private fun trim(v: Float): String {
        val s = String.format(java.util.Locale.US, "%.3f", v)
        return s.trimEnd('0').trimEnd('.')
    }
}
