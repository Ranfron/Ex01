// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** "file2" sorts before "file10", the way people expect. */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ie = i
            while (ie < a.length && a[ie].isDigit()) ie++
            var je = j
            while (je < b.length && b[je].isDigit()) je++
            val na = a.substring(i, ie).trimStart('0')
            val nb = b.substring(j, je).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ie
            j = je
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/** Folders first, then the chosen order. */
fun sortEntries(list: List<Entry>, by: SortBy, desc: Boolean): List<Entry> {
    val base: Comparator<Entry> = when (by) {
        SortBy.NAME -> Comparator<Entry> { a, b -> naturalCompare(a.name, b.name) }
        SortBy.SIZE -> Comparator<Entry> { a, b -> a.size.compareTo(b.size) }
        SortBy.DATE -> Comparator<Entry> { a, b -> a.modified.compareTo(b.modified) }
        SortBy.TYPE -> Comparator<Entry> { a, b ->
            val c = FileKinds.ext(a.name).compareTo(FileKinds.ext(b.name))
            if (c != 0) c else naturalCompare(a.name, b.name)
        }
    }
    val order: Comparator<Entry> = if (desc) base.reversed() else base
    val foldersFirst = Comparator<Entry> { a, b ->
        if (a.dir == b.dir) 0 else if (a.dir) -1 else 1
    }
    return list.sortedWith(foldersFirst.then(order))
}
