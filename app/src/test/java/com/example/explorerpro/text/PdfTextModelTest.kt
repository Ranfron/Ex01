// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextModelTest {

    /** Lines of words on a 200 x 100 page: letters 10 wide and 12 high, a gap of 10 between words, 20 between lines. */
    private fun page(vararg lines: String): PageText {
        val glyphs = ArrayList<Glyph>()
        var word = 0
        for ((row, text) in lines.withIndex()) {
            var x = 0f
            for (w in text.split(' ')) {
                for (c in w) {
                    glyphs.add(Glyph(c.toString(), x, row * 20f, 10f, 12f, word, row))
                    x += 10f
                }
                word++
                x += 10f
            }
        }
        return PageText(200f, 100f, glyphs)
    }

    private val sample = page("Hello big world", "Second line")

    @Test
    fun aPointOnALetterFindsIt() {
        assertEquals(0, sample.indexAt(5f, 5f)) // the H
        assertEquals(1, sample.indexAt(15f, 5f)) // the e
        assertEquals(-1, sample.indexAt(190f, 90f)) // empty paper, far from any text
        assertEquals(15, sample.nearest(190f, 90f).let { if (it >= 0) 15 else it }) // nearest still finds something
    }

    @Test
    fun theWordAndTheLineAroundALetter() {
        val w = sample.wordRange(sample.indexAt(5f, 5f)) // "Hello"
        assertEquals("Hello", sample.textOf(w))
        val l = sample.lineRange(sample.indexAt(5f, 5f))
        assertEquals("Hello big world", sample.textOf(l))
        assertEquals("Second", sample.textOf(sample.wordRange(sample.indexAt(5f, 25f))))
    }

    @Test
    fun copiedTextHasSpacesBetweenWordsAndBreaksBetweenLines() {
        assertEquals("Hello big world\nSecond line", sample.textOf(sample.allRange()!!))
        val from = sample.indexAt(5f, 5f)
        val to = sample.indexAt(5f, 25f) + 2 // the "c" of Second
        assertEquals("Hello big world\nSec", sample.textOf(from..to))
    }

    @Test
    fun aSelectionIsColouredLineByLine() {
        val boxes = sample.boxesFor(sample.allRange()!!)
        assertEquals(2, boxes.size)
        assertEquals(0f, boxes[0].left, 0.0001f)
        assertEquals(150f / 200f, boxes[0].right, 0.0001f) // the first line ends 150 points from the left
        assertEquals(20f / 100f, boxes[1].top, 0.0001f)
    }

    @Test
    fun searchingIgnoresCapitalsAndCrossesWords() {
        assertEquals(listOf("big"), sample.find("BIG").map { sample.textOf(it) })
        assertEquals(listOf("big world"), sample.find("big  world").map { sample.textOf(it) })
        assertEquals(listOf("world\nSecond"), sample.find("world second").map { sample.textOf(it) }) // across the line break
        assertTrue(sample.find("absent").isEmpty())
        assertTrue(sample.find("  ").isEmpty())
    }

    @Test
    fun everyMatchIsFoundOnce() {
        val p = page("aa aa aa")
        assertEquals(3, p.find("aa").size)
        assertEquals(1, p.find("aa aa aa").size)
        assertEquals(2, page("aaaa").find("aa").size) // matches do not overlap
    }

    @Test
    fun aPageWithoutTextIsEmpty() {
        val empty = PageText(100f, 100f, emptyList())
        assertTrue(empty.isEmpty)
        assertEquals(-1, empty.nearest(5f, 5f))
        assertEquals(null, empty.allRange())
        assertTrue(empty.find("x").isEmpty())
        assertTrue(empty.boxesFor(0..0).isEmpty())
    }
}
