// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** A digit counts by its value in any script ("१" is a 1 as well); anything else by its lower-case letter. */
private fun foldChar(c: Char): Char = if (c.isDigit()) '0' + c.digitToInt() else c.lowercaseChar()

/**
 * "file2" sorts before "file10", the way people expect. Leading zeros do not count ("007" and "7" are the same number),
 * and digits of every script count by their value, so the order stays consistent when Hindi and Latin digits meet (a
 * comparator that contradicts itself makes the sort throw "Comparison method violates its general contract").
 * Nothing is allocated: this runs for every comparison, hundreds of thousands of times in a big folder.
 */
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
            var sa = i
            while (sa < ie && a[sa].digitToInt() == 0) sa++
            var sb = j
            while (sb < je && b[sb].digitToInt() == 0) sb++
            val la = ie - sa
            val lb = je - sb
            if (la != lb) return la - lb
            var k = 0
            while (k < la) {
                val c = a[sa + k].digitToInt() - b[sb + k].digitToInt()
                if (c != 0) return c
                k++
            }
            i = ie
            j = je
        } else {
            val c = foldChar(ca).compareTo(foldChar(cb))
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/** An entry with its name (and, when sorting by type, its extension) read once instead of on every comparison. */
private class SortRow(val entry: Entry, val name: String, val ext: String)

/**
 * The chosen order, with the folders in front unless [foldersFirst] is off. Size and date tie often (a folder has no size
 * until it is measured), so those ties go by name, ascending in both directions; the sort is stable for everything else.
 */
fun sortEntries(list: List<Entry>, by: SortBy, desc: Boolean, foldersFirst: Boolean = true): List<Entry> {
    if (list.size < 2) return list.toList()
    val rows = ArrayList<SortRow>(list.size)
    for (e in list) {
        val name = e.name
        rows.add(SortRow(e, name, if (by == SortBy.TYPE) FileKinds.ext(name) else ""))
    }
    val base: Comparator<SortRow> = when (by) {
        SortBy.NAME -> Comparator<SortRow> { a, b -> naturalCompare(a.name, b.name) }
        SortBy.SIZE -> Comparator<SortRow> { a, b -> a.entry.size.compareTo(b.entry.size) }
        SortBy.DATE -> Comparator<SortRow> { a, b -> a.entry.modified.compareTo(b.entry.modified) }
        SortBy.TYPE -> Comparator<SortRow> { a, b ->
            val c = a.ext.compareTo(b.ext)
            if (c != 0) c else naturalCompare(a.name, b.name)
        }
    }
    val order: Comparator<SortRow> = if (desc) base.reversed() else base
    val byName = Comparator<SortRow> { a, b -> naturalCompare(a.name, b.name) }
    val ordered: Comparator<SortRow> = if (by == SortBy.SIZE || by == SortBy.DATE) order.then(byName) else order
    val dirsFirst = Comparator<SortRow> { a, b ->
        if (a.entry.dir == b.entry.dir) 0 else if (a.entry.dir) -1 else 1
    }
    rows.sortWith(if (foldersFirst) dirsFirst.then(ordered) else ordered)
    val out = ArrayList<Entry>(rows.size)
    for (r in rows) out.add(r.entry)
    return out
}
