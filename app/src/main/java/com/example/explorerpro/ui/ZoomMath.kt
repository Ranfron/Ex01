// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import kotlin.math.floor
import kotlin.math.sqrt

/** The arithmetic behind pinch-to-zoom, kept apart from the views so that it can be tested. */
object ZoomMath {

    fun clamp(value: Float, min: Float, max: Float): Float = if (value < min) min else if (value > max) max else value

    /**
     * Where the left (or top) edge of content that is [contentSize] long may sit inside a view that is [viewSize] long:
     * between `view - content` and 0 while the content is bigger than the view, and at 0 (no gap to scroll into) when it is not.
     */
    fun clampPan(offset: Float, contentSize: Float, viewSize: Float): Float =
        if (contentSize <= viewSize) 0f else clamp(offset, viewSize - contentSize, 0f)

    /** The new offset of the content that keeps the point under [focus] where it is, when the scale goes from [oldScale] to [newScale]. */
    fun anchoredOffset(offset: Float, focus: Float, oldScale: Float, newScale: Float): Float {
        if (oldScale <= 0f) return offset
        return focus - (focus - offset) * (newScale / oldScale)
    }

    /** Two quick taps: zoomed in -> back to [min]; otherwise in to [step] times [min] (never above [max]). */
    fun doubleTapTarget(current: Float, min: Float, max: Float, step: Float = 2.5f): Float =
        if (current > min * 1.25f) min else minOf(max, min * step)

    /** The next size of text when two fingers have moved apart ([factor] > 1) or together, kept between [min] and [max]. */
    fun nextTextSize(current: Float, factor: Float, min: Float, max: Float): Float = clamp(current * factor, min, max)

    /** A pinch is only worth redrawing when it changed the size by a visible amount. */
    fun worthApplying(old: Float, new: Float, minChange: Float = 0.2f): Boolean = kotlin.math.abs(new - old) >= minChange

    /** Height of a page that is [width] pixels wide, from its height / width [ratio]. At least 1. */
    fun pageHeight(width: Int, ratio: Float): Int = maxOf(1, (width * ratio).toInt())

    /**
     * The width to draw a page at: [wanted] pixels, but not so wide that the picture (width x width * ratio) has more than
     * [maxPixels] pixels, which would not fit in memory. Never below 1.
     */
    fun renderWidth(wanted: Int, ratio: Float, maxPixels: Long): Int {
        if (ratio <= 0f) return maxOf(1, wanted)
        val limit = floor(sqrt(maxPixels / ratio.toDouble())).toInt()
        return maxOf(1, minOf(wanted, limit))
    }

    /** The page that is mostly on screen: the one under the middle of the view, or null when none is. */
    fun pageNumber(position: Int, count: Int): Int = clamp(position + 1f, 1f, maxOf(1, count).toFloat()).toInt()

    // ── the list of PDF pages: where every page is, from the shapes alone ────────────────────────────────────

    /** The height of page [i] with the gap under it. */
    private fun slot(ratios: FloatArray, i: Int, width: Int, gap: Int): Int = pageHeight(width, ratios[i]) + gap

    /** The whole list, from the top of the first page to the end of the last gap. */
    fun totalHeight(ratios: FloatArray, width: Int, gap: Int): Long {
        var sum = 0L
        for (i in ratios.indices) sum += slot(ratios, i, width, gap)
        return sum
    }

    /** How far the list is scrolled when page [position] has its top at [topPx] on screen (negative = scrolled into the page). */
    fun scrollOffset(ratios: FloatArray, width: Int, gap: Int, position: Int, topPx: Int): Long {
        var sum = 0L
        for (i in 0 until minOf(position, ratios.size)) sum += slot(ratios, i, width, gap)
        return sum - topPx
    }

    /** The page at list height [y] and how far into the page that is, in pixels. y is kept inside the list. */
    fun locate(ratios: FloatArray, width: Int, gap: Int, y: Long): Pair<Int, Int> {
        if (ratios.isEmpty()) return 0 to 0
        var rest = maxOf(0L, y)
        for (i in ratios.indices) {
            val h = slot(ratios, i, width, gap)
            if (rest < h || i == ratios.lastIndex) return i to minOf(rest, h.toLong()).toInt()
            rest -= h
        }
        return 0 to 0
    }

    // ── the scroll handle (fast scroller) ────────────────────────────────────────────────────────────────────

    /** The handle is as tall as the visible part is of the whole, but never smaller than [min] (nor taller than the track). */
    fun thumbHeight(range: Long, extent: Long, track: Float, min: Float): Float {
        if (range <= 0L || extent >= range) return track
        return clamp(track * extent / range, minOf(min, track), track)
    }

    /** Where the top of the handle is on the track, for a list scrolled to [offset]. */
    fun thumbTop(offset: Long, range: Long, extent: Long, track: Float, thumb: Float): Float {
        val room = range - extent
        if (room <= 0L) return 0f
        return clamp(offset.toFloat() / room, 0f, 1f) * (track - thumb)
    }

    /** 0 (top) to 1 (end) for a finger at [y] on the track, holding the handle by its middle. */
    fun fractionFromTouch(y: Float, track: Float, thumb: Float): Float {
        val room = track - thumb
        if (room <= 0f) return 0f
        return clamp((y - thumb / 2f) / room, 0f, 1f)
    }

    // ── the file list as a grid ──────────────────────────────────────────────────────────────────────────────

    /** Fingers moving apart (factor above 1.25) make the pictures bigger = fewer columns; together (below 0.8), more. */
    fun nextSpan(span: Int, factor: Float, min: Int, max: Int): Int = when {
        factor > 1.25f -> maxOf(min, span - 1)
        factor < 0.8f -> minOf(max, span + 1)
        else -> span
    }

    // ── sharp zoom into a big picture ────────────────────────────────────────────────────────────────────────

    /**
     * A part of a picture that was turned by [degrees] (90, 180 or 270, clockwise, as the EXIF data asks), given as left, top, right,
     * bottom in pixels of the turned picture, as the same part of the original picture, which is [srcW] x [srcH].
     */
    fun unturnedRect(l: Float, t: Float, r: Float, b: Float, degrees: Int, srcW: Int, srcH: Int): FloatArray = when (degrees) {
        90 -> floatArrayOf(t, srcH - r, b, srcH - l)
        180 -> floatArrayOf(srcW - r, srcH - b, srcW - l, srcH - t)
        270 -> floatArrayOf(srcW - b, l, srcW - t, r)
        else -> floatArrayOf(l, t, r, b)
    }

    /** The power of two to read a part of a picture [region] pixels wide with so that it comes out about [wanted] wide (at least 1). */
    fun regionSample(region: Int, wanted: Int): Int {
        if (region <= 0 || wanted <= 0) return 1
        var sample = 1
        while (region / (sample * 2) >= wanted) sample *= 2
        return sample
    }

    // ── sharp tiles of a zoomed PDF page ─────────────────────────────────────────────────────────────────────

    /**
     * The part of a page that can be seen, as left, top, right, bottom in pixels of the page as it is laid out (the whole list
     * is [pageW] wide and has been moved by [pan] sideways; the page has its top at [top] in a view [viewH] high, and the view is
     * [viewW] wide). Null when less than 8 pixels of it show.
     */
    fun visiblePart(pan: Float, viewW: Float, pageW: Float, top: Float, pageH: Float, viewH: Float): FloatArray? {
        val x0 = maxOf(0f, -pan)
        val x1 = minOf(pageW, -pan + viewW)
        val y0 = maxOf(0f, -top)
        val y1 = minOf(pageH, viewH - top)
        return if (x1 - x0 < 8f || y1 - y0 < 8f) null else floatArrayOf(x0, y0, x1, y1)
    }

    /** [part] made [fraction] bigger on every side (so that a small move stays inside it), but not beyond the page. */
    fun withMargin(part: FloatArray, pageW: Float, pageH: Float, fraction: Float = 0.1f): FloatArray {
        val mx = (part[2] - part[0]) * fraction
        val my = (part[3] - part[1]) * fraction
        return floatArrayOf(maxOf(0f, part[0] - mx), maxOf(0f, part[1] - my), minOf(pageW, part[2] + mx), minOf(pageH, part[3] + my))
    }

    /** Whether [inner] lies inside [outer] (both left, top, right, bottom). */
    fun covers(outer: FloatArray, inner: FloatArray): Boolean =
        outer[0] <= inner[0] && outer[1] <= inner[1] && outer[2] >= inner[2] && outer[3] >= inner[3]

    /** The size of the picture for a part [w] x [h] pixels big: one picture pixel per screen pixel, unless that is more than [maxPixels]. */
    fun tileSize(w: Float, h: Float, maxPixels: Long): Pair<Int, Int> {
        var bw = maxOf(1, w.toInt())
        var bh = maxOf(1, h.toInt())
        if (maxPixels > 0 && bw.toLong() * bh > maxPixels) {
            val f = sqrt(maxPixels.toDouble() / (bw.toLong() * bh))
            bw = maxOf(1, (bw * f).toInt())
            bh = maxOf(1, (bh * f).toInt())
        }
        return bw to bh
    }

    // ── search in a PDF ──────────────────────────────────────────────────────────────────────────────────────

    /** The next or previous match, going round: -1 for an empty list. */
    fun wrapIndex(index: Int, count: Int): Int = if (count <= 0) -1 else ((index % count) + count) % count

    /** A rectangle in page points as fractions (0 to 1) of the page, or null when the page has no size. */
    fun normalizeRect(l: Float, t: Float, r: Float, b: Float, pageW: Float, pageH: Float): FloatArray? =
        if (pageW <= 0f || pageH <= 0f) null else floatArrayOf(l / pageW, t / pageH, r / pageW, b / pageH)

    /** The offset for scrollToPositionWithOffset that puts a match (its top at [topFraction] of the page) a third of the way down the screen. */
    fun matchOffset(topFraction: Float, pageHeight: Int, viewHeight: Int): Int = -(topFraction * pageHeight - viewHeight / 3f).toInt()
}
