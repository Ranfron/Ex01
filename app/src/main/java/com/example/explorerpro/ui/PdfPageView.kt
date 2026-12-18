// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.appcompat.widget.AppCompatImageView

/**
 * One page of a PDF. Besides the picture of the whole page it can show a [tile] (the part of the page that is on screen, drawn
 * again at full sharpness when the page is zoomed in) and the places where a search found its words.
 */
class PdfPageView(context: Context) : AppCompatImageView(context) {

    /** Every place of this page where the searched words were found, as fractions (0 to 1) of the page. */
    var highlights: List<RectF> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** The match that is being looked at: drawn stronger. */
    var focus: List<RectF> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private var tile: Bitmap? = null
    private val tileRect = RectF() // in pixels of this view
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matchPaint = Paint().apply { color = 0x55FFD400 }
    private val focusPaint = Paint().apply { color = 0x88FF8A00.toInt() }

    /** The colour filter for the tile (night mode); the picture of the page has its own, through [setColorFilter]. */
    var tileFilter: ColorFilter?
        get() = tilePaint.colorFilter
        set(value) {
            tilePaint.colorFilter = value
        }

    /** The part of the page that [tile] shows (left, top, right, bottom in pixels of this view), or null. */
    val tilePart: FloatArray?
        get() = if (tile == null) null else floatArrayOf(tileRect.left, tileRect.top, tileRect.right, tileRect.bottom)

    fun setTile(bitmap: Bitmap, part: RectF) {
        tile = bitmap
        tileRect.set(part)
        invalidate()
    }

    fun clearTile() {
        if (tile != null) {
            tile = null
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = tile
        if (t != null && !t.isRecycled) canvas.drawBitmap(t, null, tileRect, tilePaint)
        val w = width.toFloat()
        val h = height.toFloat()
        for (r in highlights) canvas.drawRect(r.left * w, r.top * h, r.right * w, r.bottom * h, matchPaint)
        for (r in focus) canvas.drawRect(r.left * w, r.top * h, r.right * w, r.bottom * h, focusPaint)
    }
}
