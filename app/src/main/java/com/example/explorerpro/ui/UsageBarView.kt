// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.google.android.material.color.MaterialColors

/** One horizontal bar made of coloured pieces (images, videos...), with rounded ends. */
class UsageBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private var segments: List<Pair<Int, Float>> = emptyList()

    /** Each piece is a colour and its share of the whole bar (0..1). What is left over stays empty. */
    fun setSegments(list: List<Pair<Int, Float>>) {
        segments = list
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        clip.reset()
        clip.addRoundRect(rect, h / 2f, h / 2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)

        paint.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh)
        canvas.drawRect(rect, paint)

        var x = 0f
        for ((color, share) in segments) {
            val piece = w * share.coerceIn(0f, 1f)
            if (piece <= 0f) continue
            paint.color = color
            canvas.drawRect(x, 0f, minOf(w, x + piece), h, paint)
            x += piece
        }
        canvas.restore()
    }
}
