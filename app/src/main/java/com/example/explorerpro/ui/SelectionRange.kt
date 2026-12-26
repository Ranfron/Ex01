// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

/** Long-press selection: everything between the row picked last and the row pressed now, in list order. */
object SelectionRange {

    fun extend(order: List<String>, selected: Set<String>, anchor: String?, target: String): Set<String> {
        val out = LinkedHashSet(selected)
        val from = if (anchor != null && anchor in selected) order.indexOf(anchor) else -1
        val to = order.indexOf(target)
        if (from < 0 || to < 0) {
            out.add(target)
        } else {
            for (i in minOf(from, to)..maxOf(from, to)) out.add(order[i])
        }
        return out
    }
}
