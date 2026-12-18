// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.OverScroller
import androidx.appcompat.widget.AppCompatEditText
import com.example.explorerpro.R
import com.google.android.material.color.MaterialColors

/**
 * The editor's text field: tells the screen when the cursor moves (for the "Ln 3, Col 7" bar) and can draw line
 * numbers in a gutter on the left. A wrapped line gets its number on the first row only.
 *
 * It also fixes two things an EditText does not do: it keeps scrolling after a flick (an EditText stops the moment the
 * finger lifts), up and down and, for text that is not wrapped, sideways; and two fingers make the text bigger or smaller
 * ([pinch]).
 */
class EditorEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {

    /** Called with the selection start and end whenever the cursor or the selection changes. */
    var onSelection: ((Int, Int) -> Unit)? = null

    /** Pinch to zoom the text; null = off. */
    var pinch: PinchTextZoom? = null

    /** Called whenever the text scrolls (the scroll handle shows itself then). */
    var onScrolled: (() -> Unit)? = null

    private val flinger = OverScroller(context)
    private var pinching = false
    private var pinchSelStart = -1
    private var pinchSelEnd = -1

    private val flingDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            flinger.forceFinished(true) // a touch stops a scroll that is still going
            return false
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent?, velocityX: Float, velocityY: Float): Boolean {
            if (layout == null) return false
            flinger.fling(scrollX, scrollY, (-velocityX).toInt(), (-velocityY).toInt(), 0, maxScrollX(), 0, maxScrollY())
            postInvalidateOnAnimation()
            return false
        }
    })

    /** How far the text can be scrolled down: its height plus the padding, less what the field shows. */
    private fun maxScrollY(): Int {
        val l = layout ?: return 0
        return maxOf(0, l.height + compoundPaddingTop + compoundPaddingBottom - height)
    }

    /** How far the text can be scrolled to the left: the longest of the lines that are on screen (or about to be) against the width. */
    private fun maxScrollX(): Int {
        val l = layout ?: return 0
        val first = l.getLineForVertical(maxOf(0, scrollY))
        val last = l.getLineForVertical(scrollY + height)
        var widest = 0f
        for (line in first..last) widest = maxOf(widest, l.getLineMax(line))
        val room = width - compoundPaddingLeft - compoundPaddingRight
        return maxOf(0, Math.ceil(widest.toDouble()).toInt() - room)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val zoom = pinch
        if (zoom != null) {
            val inProgress = zoom.onTouch(event)
            if (inProgress) {
                if (!pinching) {
                    // the first finger already started a tap or a selection: end that before the pinch takes over
                    pinching = true
                    pinchSelStart = selectionStart
                    pinchSelEnd = selectionEnd
                    flinger.forceFinished(true)
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                }
                return true
            }
            if (pinching) {
                // the pinch is over, the fingers are still lifting: those events belong to nobody
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    pinching = false
                    // what was selected before the pinch is still selected after it
                    val len = text?.length ?: 0
                    if (pinchSelStart >= 0 && pinchSelEnd >= 0 && pinchSelStart <= len && pinchSelEnd <= len &&
                        (selectionStart != pinchSelStart || selectionEnd != pinchSelEnd)
                    ) setSelection(pinchSelStart, pinchSelEnd)
                }
                return true
            }
        }
        flingDetector.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        onScrolled?.invoke()
    }

    /** Scrolls to a place that was noted earlier (kept inside the text). */
    fun restoreScroll(y: Int) {
        scrollTo(scrollX, y.coerceIn(0, maxScrollY()))
    }

    /** The number of the line (a line of the text, not a wrapped row) at the height [y] of the text. */
    private fun lineAt(y: Int): Int {
        val l = layout ?: return 1
        ensureStarts()
        val start = l.getLineStart(l.getLineForVertical(y.coerceAtLeast(0)))
        val i = java.util.Arrays.binarySearch(lineStarts, 0, lineCount, start)
        return if (i >= 0) i + 1 else -i - 1
    }

    /** What the scroll handle moves: the whole text is its length, and while it is dragged it names the line. */
    fun fastScrollSource(): FastScroller.Source = object : FastScroller.Source {
        override fun range(): Long = (layout?.height ?: 0).toLong() + compoundPaddingTop + compoundPaddingBottom

        override fun offset(): Long = scrollY.toLong()

        override fun extent(): Long = height.toLong()

        override fun scrollToFraction(fraction: Float) {
            flinger.forceFinished(true)
            scrollTo(scrollX, (fraction * maxScrollY()).toInt())
        }

        override fun label(fraction: Float): String = context.getString(R.string.editor_line_label, lineAt((fraction * maxScrollY()).toInt()))
    }

    override fun computeScroll() {
        super.computeScroll()
        if (flinger.computeScrollOffset()) {
            scrollTo(flinger.currX.coerceIn(0, maxScrollX()), flinger.currY.coerceIn(0, maxScrollY()))
            postInvalidateOnAnimation()
        }
    }

    var showLineNumbers: Boolean = false
        set(value) {
            field = value
            refreshGutter()
        }

    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val backgroundPaint = Paint()
    private var basePaddingLeft = -1
    private var gutterWidth = 0
    private var gutterDigits = 0

    // where every line of the text starts; rebuilt (once) after the text changed
    private var lineStarts = IntArray(256)
    private var lineCount = 0
    private var startsValid = false

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        startsValid = false
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun ensureStarts() {
        if (startsValid) return
        val t = text ?: return
        var n = 0
        if (lineStarts.isEmpty()) lineStarts = IntArray(256)
        lineStarts[n++] = 0
        for (i in 0 until t.length) {
            if (t[i] == '\n') {
                if (n == lineStarts.size) lineStarts = lineStarts.copyOf(n * 2)
                lineStarts[n++] = i + 1
            }
        }
        lineCount = n
        startsValid = true
    }

    /** Makes room for the gutter on the left (or gives the space back). */
    private fun refreshGutter() {
        if (basePaddingLeft < 0) basePaddingLeft = paddingLeft
        val on = showLineNumbers && (text?.length ?: 0) <= MAX_CHARS
        if (on) {
            ensureStarts()
            gutterDigits = maxOf(2, lineCount.toString().length)
            numberPaint.textSize = textSize * 0.85f
            gutterWidth = (numberPaint.measureText("8") * gutterDigits + dp(14f)).toInt()
        } else {
            gutterDigits = 0
            gutterWidth = 0
        }
        setPadding(basePaddingLeft + gutterWidth, paddingTop, paddingRight, paddingBottom)
        invalidate()
    }

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        if (showLineNumbers) refreshGutter()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showLineNumbers || gutterWidth == 0) return
        val layout = layout ?: return
        val t = text ?: return
        if (t.length > MAX_CHARS) return
        ensureStarts()

        // more digits needed (99 -> 100 lines)? make the gutter wider after this frame
        if (maxOf(2, lineCount.toString().length) != gutterDigits) post { refreshGutter() }

        // the gutter sits on top of the text, so text that scrolls sideways disappears under it
        val left = scrollX.toFloat()
        val top = scrollY.toFloat()
        backgroundPaint.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface)
        canvas.drawRect(left, top, left + gutterWidth, top + height, backgroundPaint)
        numberPaint.color = currentHintTextColor
        val right = left + gutterWidth - dp(8f)

        val first = layout.getLineForVertical(scrollY)
        val last = layout.getLineForVertical(scrollY + height)
        for (line in first..last) {
            val start = layout.getLineStart(line)
            if (start == 0 || t[start - 1] == '\n') {
                val number = java.util.Arrays.binarySearch(lineStarts, 0, lineCount, start) + 1
                if (number > 0) {
                    canvas.drawText(number.toString(), right, (layout.getLineBaseline(line) + extendedPaddingTop).toFloat(), numberPaint)
                }
            }
        }
    }

    private companion object {
        const val MAX_CHARS = 2_000_000 // above this the numbers would slow typing down
    }
}
