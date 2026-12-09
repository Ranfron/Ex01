// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText
import com.google.android.material.color.MaterialColors

/**
 * The editor's text field: tells the screen when the cursor moves (for the "Ln 3, Col 7" bar) and can draw line
 * numbers in a gutter on the left. A wrapped line gets its number on the first row only.
 */
class EditorEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {

    /** Called with the selection start and end whenever the cursor or the selection changes. */
    var onSelection: ((Int, Int) -> Unit)? = null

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
