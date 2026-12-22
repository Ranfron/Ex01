// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** The sort order and the list / grid choice a single folder was given with "This folder only". */
data class FolderView(val sortBy: SortBy, val desc: Boolean, val grid: Boolean)

/**
 * Sort order and view remembered for single folders (sort menu -> "This folder only"). A folder without an entry uses the
 * app-wide choice, exactly as before. The last [MAX] folders are kept; the oldest one makes room for a new one.
 *
 * Kept as one text of lines `path TAB sort,desc,grid` (for example `/storage/emulated/0/DCIM TAB 2,1,1`), so it fits in a
 * single preference, the same way [com.example.explorerpro.ui.ReadingMemory] keeps reading places. Pure: text in, text out.
 */
object FolderViews {

    const val MAX = 300

    fun parse(text: String): LinkedHashMap<String, FolderView> {
        val map = LinkedHashMap<String, FolderView>()
        for (line in text.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab == line.length - 1) continue
            val view = decode(line.substring(tab + 1)) ?: continue
            map[line.substring(0, tab)] = view
        }
        return map
    }

    fun serialize(map: Map<String, FolderView>): String =
        map.entries.joinToString("\n") { it.key + "\t" + encode(it.value) }

    /** Notes the view of [path]; it becomes the newest entry. A path with a tab or a line break in it is not stored. */
    fun put(map: LinkedHashMap<String, FolderView>, path: String, view: FolderView, max: Int = MAX) {
        if (path.isEmpty() || '\t' in path || '\n' in path) return
        map.remove(path)
        map[path] = view
        while (map.size > max) map.remove(map.keys.first())
    }

    fun encode(view: FolderView): String =
        view.sortBy.ordinal.toString() + "," + (if (view.desc) "1" else "0") + "," + (if (view.grid) "1" else "0")

    /** "2,1,0" -> the view; null when the text is not three numbers, or the first one is not a known sort order. */
    fun decode(text: String): FolderView? {
        val parts = text.split(',')
        if (parts.size != 3) return null
        val index = parts[0].toIntOrNull() ?: return null
        val by = SortBy.entries.getOrNull(index) ?: return null
        val desc = parts[1].toIntOrNull() ?: return null
        val grid = parts[2].toIntOrNull() ?: return null
        return FolderView(by, desc != 0, grid != 0)
    }
}
