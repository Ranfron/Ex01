// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/**
 * Compares two texts line by line (the Myers algorithm: the fewest added + removed lines). Lines that both
 * texts share at the start and the end are skipped first, which makes the usual "a few edits in a big file"
 * case fast. Two texts that are very different are reported as "too different" instead of taking forever.
 */
object TextDiff {

    enum class Kind { SAME, REMOVED, ADDED }

    /** [oldNo] / [newNo] are line numbers from 1, or 0 where the line does not exist in that text. */
    class Line(val kind: Kind, val text: String, val oldNo: Int, val newNo: Int)

    class Result(val lines: List<Line>, val added: Int, val removed: Int, val tooDifferent: Boolean) {
        val identical: Boolean get() = added == 0 && removed == 0
    }

    /** One row of the compact view: a line, or "[skipped] unchanged lines". */
    class Row(val line: Line?, val skipped: Int)

    private const val MAX_D = 2000 // edit distance the search gives up at (memory is about D x D)

    fun diff(a: List<String>, b: List<String>): Result {
        var prefix = 0
        while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) prefix++
        var suffix = 0
        while (suffix < a.size - prefix && suffix < b.size - prefix &&
            a[a.size - 1 - suffix] == b[b.size - 1 - suffix]
        ) suffix++

        val midA = a.subList(prefix, a.size - suffix)
        val midB = b.subList(prefix, b.size - suffix)

        val out = ArrayList<Line>(a.size + b.size)
        for (i in 0 until prefix) out.add(Line(Kind.SAME, a[i], i + 1, i + 1))

        var tooDifferent = false
        val ops = middle(midA, midB)
        var x = 0
        var y = 0
        if (ops == null) { // too different: everything in the middle is replaced
            tooDifferent = true
            for (line in midA) out.add(Line(Kind.REMOVED, line, prefix + (++x), 0))
            for (line in midB) out.add(Line(Kind.ADDED, line, 0, prefix + (++y)))
        } else {
            for (op in ops) {
                when (op) {
                    0 -> {
                        out.add(Line(Kind.SAME, midA[x], prefix + x + 1, prefix + y + 1))
                        x++
                        y++
                    }

                    1 -> {
                        out.add(Line(Kind.REMOVED, midA[x], prefix + x + 1, 0))
                        x++
                    }

                    else -> {
                        out.add(Line(Kind.ADDED, midB[y], 0, prefix + y + 1))
                        y++
                    }
                }
            }
        }
        for (i in 0 until suffix) {
            val ai = a.size - suffix + i
            val bi = b.size - suffix + i
            out.add(Line(Kind.SAME, a[ai], ai + 1, bi + 1))
        }
        return Result(out, out.count { it.kind == Kind.ADDED }, out.count { it.kind == Kind.REMOVED }, tooDifferent)
    }

    /** Edit script for the middle part: 0 = same line, 1 = removed from [a], 2 = added from [b]. Null = too different. */
    private fun middle(a: List<String>, b: List<String>): IntArray? {
        if (a.isEmpty() && b.isEmpty()) return IntArray(0)
        if (a.isEmpty()) return IntArray(b.size) { 2 }
        if (b.isEmpty()) return IntArray(a.size) { 1 }

        // equal lines get equal numbers, so the comparisons below are cheap
        val ids = HashMap<String, Int>()
        val ai = IntArray(a.size) { ids.getOrPut(a[it]) { ids.size } }
        val bi = IntArray(b.size) { ids.getOrPut(b[it]) { ids.size } }
        val n = ai.size
        val m = bi.size
        val max = minOf(n + m, MAX_D)
        val off = max + 1
        val v = IntArray(2 * max + 3)
        val trace = ArrayList<IntArray>()

        var found = -1
        search@ for (d in 0..max) {
            trace.add(v.copyOfRange(off - d - 1, off + d + 2)) // V as it was after round d - 1
            var k = -d
            while (k <= d) {
                var x = if (k == -d || (k != d && v[off + k - 1] < v[off + k + 1])) v[off + k + 1] else v[off + k - 1] + 1
                var y = x - k
                while (x < n && y < m && ai[x] == bi[y]) {
                    x++
                    y++
                }
                v[off + k] = x
                if (x >= n && y >= m) {
                    found = d
                    break@search
                }
                k += 2
            }
        }
        if (found < 0) return null

        // walk back from the end to the start, collecting the steps
        val reversed = ArrayList<Int>()
        var x = n
        var y = m
        for (d in found downTo 1) {
            val vs = trace[d]
            val k = x - y
            val prevK = if (k == -d || (k != d && vs[k - 1 + d + 1] < vs[k + 1 + d + 1])) k + 1 else k - 1
            val prevX = vs[prevK + d + 1]
            val prevY = prevX - prevK
            while (x > prevX && y > prevY) {
                reversed.add(0)
                x--
                y--
            }
            if (x == prevX) {
                reversed.add(2)
                y--
            } else {
                reversed.add(1)
                x--
            }
        }
        while (x > 0 && y > 0) {
            reversed.add(0)
            x--
            y--
        }
        return IntArray(reversed.size) { reversed[reversed.size - 1 - it] }
    }

    /** Only the changed lines with [context] unchanged lines around them; the rest becomes "N unchanged lines". */
    fun compact(lines: List<Line>, context: Int): List<Row> {
        val keep = BooleanArray(lines.size)
        for ((i, l) in lines.withIndex()) {
            if (l.kind != Kind.SAME) {
                for (j in maxOf(0, i - context)..minOf(lines.size - 1, i + context)) keep[j] = true
            }
        }
        val rows = ArrayList<Row>()
        var skipped = 0
        for ((i, l) in lines.withIndex()) {
            if (keep[i]) {
                if (skipped > 0) {
                    rows.add(Row(null, skipped))
                    skipped = 0
                }
                rows.add(Row(l, 0))
            } else {
                skipped++
            }
        }
        if (skipped > 0) rows.add(Row(null, skipped))
        return rows
    }

    /** Splits text into lines; "a\r\nb" and "a\nb" give the same lines, and a final newline adds no empty line. */
    fun lines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val parts = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        return if (parts.last().isEmpty()) parts.dropLast(1) else parts
    }
}
