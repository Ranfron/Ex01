// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TreemapTest {

    private fun area(r: Treemap.Rect) = r.width * r.height

    @Test
    fun theBoxesCoverTheWholeRectangle() {
        val boxes = Treemap.layout(listOf(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0), 600.0, 400.0)
        assertEquals(240_000.0, boxes.sumOf { area(it) }, 1.0)
    }

    @Test
    fun boxesAreProportionalToTheirValues() {
        val boxes = Treemap.layout(listOf(3.0, 1.0), 100.0, 100.0)
        assertEquals(7_500.0, area(boxes[0]), 1e-6)
        assertEquals(2_500.0, area(boxes[1]), 1e-6)
    }

    @Test
    fun zeroNegativeAndNotANumberGetAnEmptyBox() {
        val boxes = Treemap.layout(listOf(5.0, 0.0, -2.0, Double.NaN, 5.0), 100.0, 50.0)
        assertTrue(boxes[1].isEmpty)
        assertTrue(boxes[2].isEmpty)
        assertTrue(boxes[3].isEmpty)
        assertEquals(2_500.0, area(boxes[0]), 1e-6)
        assertEquals(2_500.0, area(boxes[4]), 1e-6)
    }

    @Test
    fun boxesStayInsideAndDoNotOverlap() {
        val boxes = Treemap.layout(listOf(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0), 600.0, 400.0)
        for (b in boxes) {
            assertTrue(b.left >= 0.0 && b.top >= 0.0)
            assertTrue(b.right <= 600.0 + 1e-6 && b.bottom <= 400.0 + 1e-6)
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]
            val c = boxes[j]
            val overlapX = minOf(a.right, c.right) - maxOf(a.left, c.left)
            val overlapY = minOf(a.bottom, c.bottom) - maxOf(a.top, c.top)
            assertTrue("boxes $i and $j overlap", !(overlapX > 1e-6 && overlapY > 1e-6))
        }
    }

    @Test
    fun emptyInputsGiveNoBoxes() {
        assertEquals(emptyList<Treemap.Rect>(), Treemap.layout(emptyList(), 100.0, 100.0))
        assertTrue(Treemap.layout(listOf(1.0), 0.0, 100.0)[0].isEmpty)
    }
}
