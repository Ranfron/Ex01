// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/**
 * Squarified treemap layout (Bruls, Huizing and van Wijk): splits a rectangle into one box per value, with each box's
 * area proportional to its value and the boxes kept close to square. Pure arithmetic, no Android types.
 */
object Treemap {

    /** A box of the layout. (left, top) is its top-left corner. */
    data class Rect(val left: Double, val top: Double, val width: Double, val height: Double) {
        val right: Double get() = left + width
        val bottom: Double get() = top + height
        val isEmpty: Boolean get() = width <= 0.0 || height <= 0.0
    }

    private val EMPTY = Rect(0.0, 0.0, 0.0, 0.0)

    /** The free part of the rectangle that is not laid out yet. */
    private class Free(val x: Double, val y: Double, val w: Double, val h: Double)

    /**
     * One box per value, in the same order as [values]. Values that are zero, negative or not finite get an empty box.
     * Every box lies inside (0, 0, [width], [height]), and their areas add up to the whole area when a value is positive.
     */
    fun layout(values: List<Double>, width: Double, height: Double): List<Rect> {
        if (!(width > 0.0 && height > 0.0)) return values.map { EMPTY }
        val boxes = Array(values.size) { EMPTY }
        val live = values.indices.filter { values[it] > 0.0 && values[it].isFinite() }
        if (live.isNotEmpty()) {
            val total = live.sumOf { values[it] }
            val area = width * height
            // biggest first; each value becomes its share of the whole area
            val queue = live.sortedByDescending { values[it] }.map { it to values[it] * area / total }

            var free = Free(0.0, 0.0, width, height)
            val row = ArrayList<Pair<Int, Double>>()
            var next = 0
            while (next < queue.size) {
                val candidate = queue[next]
                val side = minOf(free.w, free.h)
                val current = row.map { it.second }
                if (row.isEmpty() || worst(current + candidate.second, side) <= worst(current, side)) {
                    row.add(candidate)
                    next++
                } else {
                    free = placeRow(row, free, boxes)
                    row.clear()
                }
            }
            if (row.isNotEmpty()) placeRow(row, free, boxes)
        }
        return boxes.map { if (it.isEmpty) EMPTY else fit(it, width, height) }
    }

    /** The worst aspect ratio of a row of [areas] laid along a side of length [side] (smaller is squarer). */
    private fun worst(areas: List<Double>, side: Double): Double {
        if (areas.isEmpty()) return 0.0
        if (!(side > 0.0)) return Double.MAX_VALUE
        var sum = 0.0
        var biggest = 0.0
        var smallest = Double.MAX_VALUE
        for (a in areas) {
            sum += a
            if (a > biggest) biggest = a
            if (a < smallest) smallest = a
        }
        val s2 = sum * sum
        val side2 = side * side
        return maxOf(side2 * biggest / s2, s2 / (side2 * smallest))
    }

    /** Puts [row] along the shorter side of [free] and returns what is still free. */
    private fun placeRow(row: List<Pair<Int, Double>>, free: Free, boxes: Array<Rect>): Free {
        var sum = 0.0
        for ((_, area) in row) sum += area
        return if (free.w >= free.h) {
            // a vertical strip on the left edge
            val strip = if (free.h > 0.0) sum / free.h else 0.0
            var top = free.y
            for ((index, area) in row) {
                val boxH = if (strip > 0.0) area / strip else 0.0
                boxes[index] = Rect(free.x, top, strip, boxH)
                top += boxH
            }
            Free(free.x + strip, free.y, free.w - strip, free.h)
        } else {
            // a horizontal strip along the top edge
            val strip = if (free.w > 0.0) sum / free.w else 0.0
            var left = free.x
            for ((index, area) in row) {
                val boxW = if (strip > 0.0) area / strip else 0.0
                boxes[index] = Rect(left, free.y, boxW, strip)
                left += boxW
            }
            Free(free.x, free.y + strip, free.w, free.h - strip)
        }
    }

    /** Keeps a box inside the rectangle, so rounding never pushes it over the edge. */
    private fun fit(r: Rect, width: Double, height: Double): Rect {
        val left = r.left.coerceIn(0.0, width)
        val top = r.top.coerceIn(0.0, height)
        val right = minOf(r.right, width).coerceAtLeast(left)
        val bottom = minOf(r.bottom, height).coerceAtLeast(top)
        return Rect(left, top, right - left, bottom - top)
    }
}
