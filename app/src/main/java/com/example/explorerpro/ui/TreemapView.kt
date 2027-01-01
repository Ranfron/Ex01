// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import com.example.explorerpro.fs.Treemap

/**
 * Disk map of the storage analyzer: one box per item, sized by its bytes. A tap on a box calls the listener with the
 * index of that item. Labels are drawn only in boxes that are big enough to show them.
 */
class TreemapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    class Item(val label: String, val detail: String, val value: Double, val color: Int)

    private var items: List<Item> = emptyList()
    private var boxes: List<Treemap.Rect> = emptyList()
    private var tapListener: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val gap = 4f * density
    private val pad = 8f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nameText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f * this@TreemapView.density; isFakeBoldText = true }
    private val detailText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f * this@TreemapView.density }
    private val rect = RectF()

    /** Shows [newItems]. [tap] gets the index (in [newItems]) of the box that was tapped. */
    fun setItems(newItems: List<Item>, tap: (Int) -> Unit) {
        items = newItems
        tapListener = tap
        relayout()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout()
    }

    private fun relayout() {
        boxes = Treemap.layout(items.map { it.value }, width.toDouble(), height.toDouble())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (i in boxes.indices) {
            val box = boxes[i]
            if (box.isEmpty) continue
            val item = items[i]
            rect.set(
                (box.left + gap / 2).toFloat(),
                (box.top + gap / 2).toFloat(),
                (box.right - gap / 2).toFloat(),
                (box.bottom - gap / 2).toFloat()
            )
            fill.color = item.color
            fill.shader = android.graphics.LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                ColorUtils.blendARGB(item.color, Color.WHITE, 0.22f), item.color, android.graphics.Shader.TileMode.CLAMP)
            val corner = minOf(12f * density, rect.width() / 4, rect.height() / 4)
            canvas.drawRoundRect(rect, corner, corner, fill)
            if (rect.width() < 48f * density || rect.height() < 34f * density) continue

            // black or white text, whichever reads better on this colour
            val textColor = if (ColorUtils.calculateLuminance(item.color) > 0.45) Color.BLACK else Color.WHITE
            nameText.color = textColor
            detailText.color = textColor
            val maxWidth = rect.width() - 2 * pad
            val name = TextUtils.ellipsize(item.label, nameText, maxWidth, TextUtils.TruncateAt.END)
            val nameY = rect.top + pad + nameText.textSize
            canvas.drawText(name.toString(), rect.left + pad, nameY, nameText)
            val detailY = nameY + detailText.textSize + 2 * density
            if (detailY < rect.bottom - pad) {
                val detail = TextUtils.ellipsize(item.detail, detailText, maxWidth, TextUtils.TruncateAt.END)
                canvas.drawText(detail.toString(), rect.left + pad, detailY, detailText)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val index = indexAt(event.x, event.y)
                if (index >= 0) {
                    performClick()
                    tapListener?.invoke(index)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun indexAt(x: Float, y: Float): Int {
        for (i in boxes.indices) {
            val b = boxes[i]
            if (!b.isEmpty && x >= b.left && x < b.right && y >= b.top && y < b.bottom) return i
        }
        return -1
    }
}
