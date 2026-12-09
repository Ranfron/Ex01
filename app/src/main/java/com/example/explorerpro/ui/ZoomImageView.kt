// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

/**
 * A picture you can pinch to zoom, double-tap to zoom, drag around and (when it is not zoomed)
 * swipe left or right to go to the next or previous picture.
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    /** -1 = previous picture, +1 = next picture. */
    var onSwipe: ((Int) -> Unit)? = null
    var onTap: (() -> Unit)? = null

    private val matrixNow = Matrix()
    private val values = FloatArray(9)
    private var fitScale = 1f

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeDistance = 96f * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downTime = 0L
    private var moved = false
    private var multiTouch = false
    private var lastTapTime = 0L

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val singleTap = Runnable { onTap?.invoke() }

    init {
        scaleType = ImageView.ScaleType.MATRIX
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    private fun scaleNow(): Float {
        matrixNow.getValues(values)
        return values[Matrix.MSCALE_X]
    }

    private fun isZoomed(): Boolean = scaleNow() > fitScale * 1.02f

    /** Shows the whole picture, centred. */
    private fun fit() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width == 0 || height == 0) return
        fitScale = minOf(width / dw, height / dh)
        matrixNow.reset()
        matrixNow.postScale(fitScale, fitScale)
        matrixNow.postTranslate((width - dw * fitScale) / 2f, (height - dh * fitScale) / 2f)
        imageMatrix = matrixNow
    }

    private fun zoomBy(factor: Float, px: Float, py: Float) {
        val current = scaleNow()
        if (current <= 0f) return
        val target = (current * factor).coerceIn(fitScale, fitScale * 6f)
        val f = target / current
        matrixNow.postScale(f, f, px, py)
        keepInside()
        imageMatrix = matrixNow
    }

    /** No empty border while zoomed in, and the picture stays centred when it is smaller than the view. */
    private fun keepInside() {
        val d = drawable ?: return
        val r = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        matrixNow.mapRect(r)
        var dx = 0f
        var dy = 0f
        if (r.width() <= width) {
            dx = (width - r.width()) / 2f - r.left
        } else if (r.left > 0f) {
            dx = -r.left
        } else if (r.right < width) {
            dx = width - r.right
        }
        if (r.height() <= height) {
            dy = (height - r.height()) / 2f - r.top
        } else if (r.top > 0f) {
            dy = -r.top
        } else if (r.bottom < height) {
            dy = height - r.bottom
        }
        matrixNow.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downTime = event.eventTime
                moved = false
                multiTouch = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                moved = true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val remaining = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(remaining)
                lastY = event.getY(remaining)
            }

            MotionEvent.ACTION_MOVE -> {
                if (!scaler.isInProgress && event.pointerCount == 1) {
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) moved = true
                    if (isZoomed()) {
                        matrixNow.postTranslate(event.x - lastX, event.y - lastY)
                        keepInside()
                        imageMatrix = matrixNow
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!multiTouch) finishGesture(event)
            }
        }
        return true
    }

    private fun finishGesture(event: MotionEvent) {
        val dx = event.x - downX
        val dy = event.y - downY
        if (!moved && event.eventTime - downTime < 300L) {
            // a tap: two quick taps zoom, one tap (after a short wait) toggles the bars
            val now = event.eventTime
            if (now - lastTapTime < 300L) {
                removeCallbacks(singleTap)
                lastTapTime = 0L
                val target = if (isZoomed()) fitScale else fitScale * 2.5f
                zoomBy(target / scaleNow(), event.x, event.y)
            } else {
                lastTapTime = now
                postDelayed(singleTap, 300L)
            }
        } else if (!isZoomed() && abs(dx) > swipeDistance && abs(dx) > abs(dy) * 1.5f) {
            onSwipe?.invoke(if (dx < 0f) 1 else -1)
        }
    }
}
