// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatImageView

/**
 * One page of a PDF. Besides the picture of the whole page it can show a [tile] (the part of the page that is on screen, drawn
 * again at full sharpness when the page is zoomed in), the places where a search found its words and the selected text. A long
 * press starts a selection and the finger can then drag to make it longer; the callbacks tell the screen (all positions are
 * fractions, 0 to 1, of the page).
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

    /** The selected text, as fractions of the page. */
    var selection: List<RectF> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** A long press: return true when a selection was started (then the finger may keep dragging). */
    var onLongPress: ((Float, Float) -> Boolean)? = null
    var onDrag: ((Float, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    var onTap: (() -> Unit)? = null
    private var selecting = false

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onLongPress(e: MotionEvent) {
            if (width == 0 || height == 0) return
            if (onLongPress?.invoke(e.x / width, e.y / height) == true) {
                selecting = true
                parent?.requestDisallowInterceptTouchEvent(true) // scrolling and zooming must not take the finger now
            }
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onTap?.invoke()
            return false
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestures.onTouchEvent(event)
        if (selecting) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (width > 0 && height > 0) onDrag?.invoke(event.x / width, event.y / height)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    selecting = false
                    onDragEnd?.invoke()
                }
            }
        }
        return true // every touch is ours, so that the long press is seen; scrolling takes over by itself
    }

    private var tile: Bitmap? = null
    private val tileRect = RectF() // in pixels of this view
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matchPaint = Paint().apply { color = 0x55FFD400 }
    private val focusPaint = Paint().apply { color = 0x88FF8A00.toInt() }
    private val selectionPaint = Paint().apply { color = 0x553D8BFF }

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
        for (r in selection) canvas.drawRect(r.left * w, r.top * h, r.right * w, r.bottom * h, selectionPaint)
    }
}
