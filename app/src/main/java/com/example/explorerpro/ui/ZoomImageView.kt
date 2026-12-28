// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Matrix
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.OverScroller
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

/**
 * A picture you can pinch to zoom, double-tap to zoom (animated), drag around and flick (it keeps gliding after the finger
 * lifts) and, when it is not zoomed, swipe left or right to go to the next or previous picture.
 */
private val sharpExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "sharp-zoom").apply { isDaemon = true }
}

class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    /** -1 = previous picture, +1 = next picture. */
    var onSwipe: ((Int) -> Unit)? = null
    var canSwipe: ((Int) -> Boolean)? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    /** The picture follows the finger. Screen coordinates, because the view itself moves. */
    private fun follow(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animate().cancel()
                translationX = 0f
                alpha = 1f
                downRawX = event.rawX
                downRawY = event.rawY
                dragging = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                translationX = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                if (!dragging) {
                    dragging = !isZoomed() && event.pointerCount == 1 && abs(dx) > slop && abs(dx) > abs(event.rawY - downRawY)
                }
                if (dragging) translationX = if (canSwipe?.invoke(if (dx < 0f) 1 else -1) != false) dx else dx / 4f
            }
        }
    }

    /** A short drag or a quick flick is enough; otherwise the picture springs back. */
    private fun release(event: MotionEvent) {
        dragging = false
        val dx = event.rawX - downRawX
        val direction = if (dx < 0f) 1 else -1
        val time = (event.eventTime - downTime).coerceAtLeast(1L)
        val flick = abs(dx) > slop * 2 && abs(dx) / time > 0.3f * resources.displayMetrics.density
        if ((abs(dx) > width * 0.18f || flick) && canSwipe?.invoke(direction) != false) {
            animate().translationX(-direction * width.toFloat()).alpha(0f).setDuration(130L).withEndAction {
                translationX = direction * width * 0.3f
                onSwipe?.invoke(direction)
            }.start()
        } else {
            animate().translationX(0f).setDuration(220L).start()
        }
    }
    var onTap: (() -> Unit)? = null

    /** The picture file behind the bitmap, for reading a sharper part of it when zoomed in. */
    class SharpSource(val path: String, val sample: Int, val degrees: Int, val width: Int, val height: Int)

    /**
     * Set when the bitmap is a smaller copy of [SharpSource.path] (smaller by [SharpSource.sample], turned by [SharpSource.degrees]
     * as its EXIF data asks; [SharpSource.width] and [SharpSource.height] are the size of the file): zoomed in, the part on screen
     * is read from the file at full detail.
     */
    var sharpSource: SharpSource? = null
        set(value) {
            field = value
            clearSharp()
        }

    private var sharpBitmap: Bitmap? = null
    private val sharpRect = RectF() // the part that the sharp bitmap shows, in coordinates of the shown bitmap
    private var sharpGeneration = 0
    private val sharpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val sharpTask = Runnable { startSharp() }
    private var watchedScale = 0f
    private var watchedX = 0f
    private var watchedY = 0f

    private val matrixNow = Matrix()
    private val values = FloatArray(9)
    private var fitScale = 1f

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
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

    private val flinger = OverScroller(context)
    private var flingX = 0
    private var flingY = 0
    private var zoomAnimator: ValueAnimator? = null

    private val flingDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            flinger.forceFinished(true) // a touch stops a glide that is still going
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (!isZoomed() || scaler.isInProgress || multiTouch) return false
            val d = drawable ?: return false
            val r = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
            matrixNow.mapRect(r)
            // along an edge the picture is bigger than the view it may glide inside the view; along the other it stays where it is
            val minX = if (r.width() > width) (width - r.width()).toInt() else r.left.toInt()
            val maxX = if (r.width() > width) 0 else r.left.toInt()
            val minY = if (r.height() > height) (height - r.height()).toInt() else r.top.toInt()
            val maxY = if (r.height() > height) 0 else r.top.toInt()
            flingX = r.left.toInt()
            flingY = r.top.toInt()
            flinger.fling(flingX, flingY, velocityX.toInt(), velocityY.toInt(), minX, maxX, minY, maxY)
            postInvalidateOnAnimation()
            return true
        }
    })

    init {
        scaleType = ImageView.ScaleType.MATRIX
    }

    override fun setImageBitmap(bm: Bitmap?) {
        clearSharp()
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

    private fun clearSharp() {
        sharpGeneration++
        removeCallbacks(sharpTask)
        sharpBitmap = null
        invalidate()
    }

    /** Draws the sharp part over the picture, and notices when the picture was moved or zoomed so a new sharp part can be read. */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sharpSource == null || drawable == null) return
        val sharp = sharpBitmap
        if (sharp != null && !sharp.isRecycled && scaleNow() >= fitScale * 1.5f) {
            val dest = RectF(sharpRect)
            matrixNow.mapRect(dest) // follows the picture while it is moved, so it stays in place
            canvas.drawBitmap(sharp, null, dest, sharpPaint)
        }
        matrixNow.getValues(values)
        val changed = values[Matrix.MSCALE_X] != watchedScale || values[Matrix.MTRANS_X] != watchedX || values[Matrix.MTRANS_Y] != watchedY
        if (changed) {
            watchedScale = values[Matrix.MSCALE_X]
            watchedX = values[Matrix.MTRANS_X]
            watchedY = values[Matrix.MTRANS_Y]
            removeCallbacks(sharpTask)
            postDelayed(sharpTask, 250L) // a moment after the fingers stopped
        }
    }

    /** Reads the part of the picture that is on screen at full detail (about one picture pixel per screen pixel). */
    private fun startSharp() {
        val source = sharpSource ?: return
        val d = drawable ?: return
        if (scaleNow() < fitScale * 1.5f || width == 0) {
            sharpBitmap = null
            invalidate()
            return
        }
        val inverse = Matrix()
        if (!matrixNow.invert(inverse)) return
        val visible = RectF(0f, 0f, width.toFloat(), height.toFloat())
        inverse.mapRect(visible)
        val whole = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        if (!visible.intersect(whole)) return
        // a margin round the screen, so that a small move does not leave the sharp part
        visible.inset(-visible.width() * 0.15f, -visible.height() * 0.15f)
        if (!visible.intersect(whole)) return
        // the part on screen, in pixels of the full-size picture as it is shown (turned), then as it lies in the file
        val k = source.sample.toFloat()
        val u = ZoomMath.unturnedRect(
            visible.left * k, visible.top * k, visible.right * k, visible.bottom * k, source.degrees, source.width, source.height
        )
        val region = Rect(u[0].toInt(), u[1].toInt(), u[2].toInt(), u[3].toInt())
        if (region.width() < 2 || region.height() < 2) return
        val outSample = ZoomMath.regionSample((visible.width() * k).toInt(), (width * 1.3f).toInt())
        val generation = ++sharpGeneration
        val shown = RectF(visible)
        sharpExecutor.execute {
            var decoded: Bitmap? = null
            try {
                @Suppress("DEPRECATION")
                val decoder = BitmapRegionDecoder.newInstance(source.path, false)
                if (decoder != null) {
                    val ok = Rect(region)
                    ok.intersect(0, 0, decoder.width, decoder.height)
                    val part = decoder.decodeRegion(ok, BitmapFactory.Options().apply { inSampleSize = outSample })
                    decoder.recycle()
                    decoded = if (part != null && source.degrees != 0) {
                        val turn = Matrix()
                        turn.postRotate(source.degrees.toFloat())
                        Bitmap.createBitmap(part, 0, 0, part.width, part.height, turn, true)
                    } else {
                        part
                    }
                }
            } catch (_: Exception) {
                // not a picture the region reader can open (some formats): the normal picture stays
            } catch (_: OutOfMemoryError) {
                // too big for this phone: the same
            }
            post {
                if (generation == sharpGeneration && decoded != null) {
                    sharpBitmap = decoded
                    sharpRect.set(shown)
                    invalidate()
                }
            }
        }
    }

    override fun computeScroll() {
        super.computeScroll()
        if (flinger.computeScrollOffset()) {
            matrixNow.postTranslate((flinger.currX - flingX).toFloat(), (flinger.currY - flingY).toFloat())
            flingX = flinger.currX
            flingY = flinger.currY
            keepInside()
            imageMatrix = matrixNow
            postInvalidateOnAnimation()
        }
    }

    /** Zooms to [target] around ([px], [py]) in a fifth of a second instead of at once. */
    private fun animateZoom(target: Float, px: Float, py: Float) {
        zoomAnimator?.cancel()
        val animator = ValueAnimator.ofFloat(scaleNow(), target)
        animator.duration = 200L
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener {
            val now = scaleNow()
            if (now > 0f) zoomBy((it.animatedValue as Float) / now, px, py)
        }
        zoomAnimator = animator
        animator.start()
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
        follow(event)
        scaler.onTouchEvent(event)
        flingDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                zoomAnimator?.cancel()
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
        if (dragging) {
            release(event)
            return
        }
        if (!moved && event.eventTime - downTime < 300L) {
            // a tap: two quick taps zoom, one tap (after a short wait) toggles the bars
            val now = event.eventTime
            if (now - lastTapTime < 300L) {
                removeCallbacks(singleTap)
                lastTapTime = 0L
                val target = if (isZoomed()) fitScale else fitScale * 2.5f
                animateZoom(target, event.x, event.y)
            } else {
                lastTapTime = now
                postDelayed(singleTap, 300L)
            }
        }
    }
}
