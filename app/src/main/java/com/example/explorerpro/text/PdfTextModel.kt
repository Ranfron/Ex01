// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/** One character of a PDF page and where it sits, in points from the top left of the page. [word] and [line] number the word and the line it belongs to. */
class Glyph(val text: String, val x: Float, val y: Float, val w: Float, val h: Float, val word: Int, val line: Int)

/** A rectangle as fractions (0 to 1) of the width and height of a page. */
class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * The text of one PDF page with the place of every character, so that a finger can pick words, a selection can be drawn and
 * copied, and a search can show where it found something. The characters are in reading order. Nothing here depends on Android
 * or on the library that read the PDF.
 */
class PageText(val width: Float, val height: Float, val glyphs: List<Glyph>) {

    val isEmpty: Boolean get() = glyphs.isEmpty()

    private fun distanceSquared(i: Int, px: Float, py: Float): Float {
        val g = glyphs[i]
        val dx = if (px < g.x) g.x - px else if (px > g.x + g.w) px - (g.x + g.w) else 0f
        val dy = if (py < g.y) g.y - py else if (py > g.y + g.h) py - (g.y + g.h) else 0f
        return dx * dx + dy * dy
    }

    /** The character closest to the point, however far away; -1 for a page without text. */
    fun nearest(px: Float, py: Float): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for (i in glyphs.indices) {
            val d = distanceSquared(i, px, py)
            if (d < bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best
    }

    /** The character under (or within [tolerance] points of) the point, or -1 when the finger is on empty paper. */
    fun indexAt(px: Float, py: Float, tolerance: Float = 12f): Int {
        val i = nearest(px, py)
        return if (i >= 0 && distanceSquared(i, px, py) <= tolerance * tolerance) i else -1
    }

    /** All the characters of the word that character [i] is in. */
    fun wordRange(i: Int): IntRange {
        val word = glyphs[i].word
        var a = i
        var b = i
        while (a > 0 && glyphs[a - 1].word == word) a--
        while (b < glyphs.size - 1 && glyphs[b + 1].word == word) b++
        return a..b
    }

    /** All the characters of the line that character [i] is on. */
    fun lineRange(i: Int): IntRange {
        val line = glyphs[i].line
        var a = i
        var b = i
        while (a > 0 && glyphs[a - 1].line == line) a--
        while (b < glyphs.size - 1 && glyphs[b + 1].line == line) b++
        return a..b
    }

    /** The whole page, or null when it has no text. */
    fun allRange(): IntRange? = if (glyphs.isEmpty()) null else 0..glyphs.lastIndex

    /** The text of the characters in [range]: a space between words, a line break between lines. */
    fun textOf(range: IntRange): String {
        val sb = StringBuilder()
        for (k in range) {
            if (k < 0 || k >= glyphs.size) continue
            val g = glyphs[k]
            if (k > range.first && k > 0) {
                val before = glyphs[k - 1]
                if (g.word != before.word) sb.append(if (g.line != before.line) '\n' else ' ')
            }
            sb.append(g.text)
        }
        return sb.toString()
    }

    /** The places to colour for the characters in [range]: one box for every line they are on. */
    fun boxesFor(range: IntRange): List<Box> {
        if (width <= 0f || height <= 0f) return emptyList()
        val out = ArrayList<Box>()
        var line = -1
        var l = 0f
        var t = 0f
        var r = 0f
        var b = 0f
        fun flush() {
            if (line >= 0) out.add(Box(l / width, t / height, r / width, b / height))
        }
        for (k in range) {
            if (k < 0 || k >= glyphs.size) continue
            val g = glyphs[k]
            if (g.line != line) {
                flush()
                line = g.line
                l = g.x
                t = g.y
                r = g.x + g.w
                b = g.y + g.h
            } else {
                l = minOf(l, g.x)
                t = minOf(t, g.y)
                r = maxOf(r, g.x + g.w)
                b = maxOf(b, g.y + g.h)
            }
        }
        flush()
        return out
    }

    /**
     * Every place where [query] is in the text (capitals do not matter; words may be on different lines), as ranges of
     * characters. Matches do not overlap.
     */
    fun find(query: String): List<IntRange> {
        val q = query.trim().lowercase().replace(Regex("\\s+"), " ")
        if (q.isEmpty() || glyphs.isEmpty()) return emptyList()
        val flat = StringBuilder()
        val owner = ArrayList<Int>() // the character of the page that every letter of [flat] belongs to
        for (k in glyphs.indices) {
            if (k > 0 && glyphs[k].word != glyphs[k - 1].word) {
                flat.append(' ')
                owner.add(k - 1)
            }
            for (c in glyphs[k].text.lowercase()) {
                flat.append(c)
                owner.add(k)
            }
        }
        val text = flat.toString()
        val out = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val at = text.indexOf(q, from)
            if (at < 0) break
            out.add(owner[at]..owner[at + q.length - 1])
            from = at + q.length
        }
        return out
    }
}
