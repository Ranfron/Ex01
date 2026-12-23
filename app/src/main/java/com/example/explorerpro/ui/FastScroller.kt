// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors

/**
 * A handle on the right edge for long documents: it shows where you are while you scroll and fades after a moment; grab
 * it and drag to jump anywhere, with a label ("Page 12 / 80") next to it. Lay it over the scrolling view (same size). It
 * only takes a touch that starts on the handle while it is showing, everything else goes through to the view below.
 */
class FastScroller @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** What the handle scrolls. All lengths are in pixels of the scrolled content. */
    interface Source {
        fun range(): Long
        fun offset(): Long
        fun extent(): Long

        /** Scrolls to [fraction] (0 = top, 1 = the end). */
        fun scrollToFraction(fraction: Float)

        /** The text beside the handle while it is dragged. */
        fun label(fraction: Float): String
    }

    var source: Source? = null

    /**
     * Stays on screen with a thin line to run along (for a long file list). Otherwise the handle appears while the content
     * scrolls and fades away again, as in the editor and the PDF viewer.
     */
    var persistent: Boolean = false
        set(value) {
            field = value
            removeCallbacks(hide)
            animate().cancel()
            alpha = if (value) 1f else 0f
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val thumbWidth = 6 * density
    private val minThumb = 48 * density
    private val grab = 40 * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * density }
    private val rect = RectF()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private var dragging = false
    private var fraction = 0f
    private val hide = Runnable { animate().alpha(0f).setDuration(300L).start() }

    init {
        alpha = 0f
        paint.color = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        line.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        bubble.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest)
        text.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
    }

    /** Tell the handle the content moved: it appears, and goes away again a moment later. */
    fun onSourceScrolled() {
        if (source == null) return
        removeCallbacks(hide)
        animate().cancel()
        alpha = 1f
        invalidate()
        if (!dragging && !persistent) postDelayed(hide, 1500L)
    }

    private fun track(): Float = height.toFloat()

    private fun thumbHeight(s: Source): Float = ZoomMath.thumbHeight(s.range(), s.extent(), track(), minThumb)

    private fun thumbTop(s: Source, thumb: Float): Float = ZoomMath.thumbTop(s.offset(), s.range(), s.extent(), track(), thumb)

    override fun onDraw(canvas: Canvas) {
        val s = source ?: return
        if (alpha == 0f || s.range() <= s.extent()) return
        val thumb = thumbHeight(s)
        val top = if (dragging) ZoomMath.clamp(fraction * (track() - thumb), 0f, track() - thumb) else thumbTop(s, thumb)
        val w = if (dragging) thumbWidth * 1.6f else thumbWidth
        val right = width - 2 * density
        if (persistent) {
            val middle = right - thumbWidth / 2f
            canvas.drawRect(middle - density, 0f, middle + density, track(), line)
        }
        rect.set(right - w, top, right, top + thumb)
        canvas.drawRoundRect(rect, w, w, paint)
        if (dragging) {
            val label = s.label(fraction)
            val pad = 12 * density
            val bw = text.measureText(label) + 2 * pad
            val bh = text.textSize + 2 * pad * 0.7f
            val bx = rect.left - 10 * density - bw
            val by = ZoomMath.clamp(top + thumb / 2f - bh / 2f, 0f, height - bh)
            val box = RectF(bx, by, bx + bw, by + bh)
            canvas.drawRoundRect(box, bh / 2f, bh / 2f, bubble)
            canvas.drawText(label, bx + pad, by + bh / 2f - (text.ascent() + text.descent()) / 2f, text)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val s = source ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (alpha < 0.3f || s.range() <= s.extent()) return false
                val thumb = thumbHeight(s)
                val top = thumbTop(s, thumb)
                val onHandle = event.x >= width - grab && event.y >= top - 12 * density && event.y <= top + thumb + 12 * density
                if (!onHandle) return false
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                removeCallbacks(hide)
                move(s, event.y)
                return true
            }

            MotionEvent.ACTION_MOVE -> if (dragging) {
                move(s, event.y)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                invalidate()
                if (!persistent) postDelayed(hide, 1000L)
                return true
            }
        }
        return dragging
    }

    private fun move(s: Source, y: Float) {
        fraction = ZoomMath.fractionFromTouch(y, track(), thumbHeight(s))
        s.scrollToFraction(fraction)
        invalidate()
    }
}
