// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Holds the list of PDF pages and lets it be zoomed: pinch, double-tap, or [zoomTo]. The list is made wider than the screen
 * (width x zoom) and moved sideways with one finger; up and down is the list's own scrolling, so fling and the scroll bar
 * work as always. While the fingers are still moving the list is only stretched on screen (smooth, nothing is redrawn);
 * when they lift, the new size is made real: the pages are drawn again at the new width ([onZoomCommitted]) and the page
 * that was under the fingers stays there.
 */
class PdfZoomLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 5f
    }

    /** Called after the zoom was made real, with the new zoom; the pages must be drawn again at [contentWidth]. */
    var onZoomCommitted: ((Float) -> Unit)? = null

    /** The height a page will have at the given position when the list is [width] wide (needed to keep the place on screen). */
    var itemHeight: ((position: Int, width: Int) -> Int)? = null

    /** Called when the picture has come to rest (a pinch or a sideways move ended): a good moment to draw the sharp part. */
    var onSettled: (() -> Unit)? = null

    var zoom = 1f
        private set

    /** How far the list has been moved sideways (0 or less). */
    val panOffset: Float get() = panX

    /** The width of the list: the view's width times the zoom. */
    val contentWidth: Int get() = (width * zoom).toInt().coerceAtLeast(1)

    private var panX = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var panning = false
    private var animator: ValueAnimator? = null

    private val list: RecyclerView
        get() = getChildAt(0) as RecyclerView

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            animator?.cancel()
            beginTransient(detector.focusX, detector.focusY)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val target = ZoomMath.clamp(zoom * transientScale * detector.scaleFactor, MIN_ZOOM, MAX_ZOOM)
            setTransient(target / zoom, detector.focusX, detector.focusY)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            commit(zoom * transientScale, detector.focusX, detector.focusY)
        }
    })

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomTo(ZoomMath.doubleTapTarget(zoom, MIN_ZOOM, MAX_ZOOM), e.x, e.y)
            return true
        }
    })

    // ── the stretch that is shown while the fingers are down ─────────────────────────────────────────────────

    private var transientScale = 1f

    private fun beginTransient(fx: Float, fy: Float) {
        transientScale = 1f
        val child = list
        // the pivot is a point of the list itself, so the point under the fingers does not move when the list is stretched
        child.pivotX = fx - panX
        child.pivotY = fy
    }

    private fun setTransient(scale: Float, fx: Float, fy: Float) {
        transientScale = scale
        val child = list
        child.scaleX = scale
        child.scaleY = scale
        // fingers that drift while pinching drag the picture along
        child.translationX = fx - child.pivotX
        child.translationY = fy - child.pivotY
    }

    private fun resetTransient() {
        transientScale = 1f
        val child = list
        child.scaleX = 1f
        child.scaleY = 1f
        child.translationY = 0f
        child.translationX = panX
    }

    /** Makes the zoom real: the list gets its new width, the pages are asked to be drawn again, and the place on screen is kept. */
    private fun commit(newZoom: Float, fx: Float, fy: Float) {
        val child = list
        val oldZoom = zoom
        val z = ZoomMath.clamp(newZoom, MIN_ZOOM, MAX_ZOOM)

        // the point of the list (at the old zoom, unstretched) that is under the fingers now: undo the stretch and the shift
        val s = if (transientScale == 0f) 1f else transientScale
        val localX = child.pivotX + (fx - child.translationX - child.pivotX) / s
        val localY = child.pivotY + (fy - child.translationY - child.pivotY) / s

        val manager = child.layoutManager as? LinearLayoutManager
        val under = child.findChildViewUnder(localX.coerceIn(0f, child.width.toFloat()), localY.coerceIn(0f, child.height.toFloat()))
        val position = if (under != null) child.getChildAdapterPosition(under) else RecyclerView.NO_POSITION
        val fraction = if (under != null && under.height > 0) ((localY - under.top) / under.height).coerceIn(0f, 1f) else 0f

        val newWidth = (width * z).toInt().coerceAtLeast(1)
        panX = ZoomMath.clampPan(fx - localX * (z / oldZoom), newWidth.toFloat(), width.toFloat())
        zoom = z

        val params = child.layoutParams
        params.width = newWidth
        child.layoutParams = params
        resetTransient()
        onZoomCommitted?.invoke(z)
        onSettled?.invoke()

        if (manager != null && position != RecyclerView.NO_POSITION) {
            val h = itemHeight?.invoke(position, newWidth) ?: under!!.height
            manager.scrollToPositionWithOffset(position, (fy - fraction * h).toInt())
        }
    }

    /** Zooms (with a short animation) to [target] around the point ([fx], [fy]) of this view; centre when not given. */
    fun zoomTo(target: Float, fx: Float = width / 2f, fy: Float = height / 2f) {
        val goal = ZoomMath.clamp(target, MIN_ZOOM, MAX_ZOOM)
        if (abs(goal - zoom) < 0.001f) return
        animator?.cancel()
        beginTransient(fx, fy)
        val ratio = goal / zoom
        val a = ValueAnimator.ofFloat(1f, ratio)
        a.duration = 220L
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { setTransient(it.animatedValue as Float, fx, fy) }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: android.animation.Animator) {
                cancelled = true
                resetTransient()
            }

            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (!cancelled) commit(goal, fx, fy)
            }
        })
        animator = a
        a.start()
    }

    /** Sets the zoom at once, centred, without animation: for coming back to a file where it was left. */
    fun restoreZoom(z: Float) {
        val goal = ZoomMath.clamp(z, MIN_ZOOM, MAX_ZOOM)
        if (width == 0 || abs(goal - zoom) < 0.001f) return
        zoom = goal
        val child = list
        val params = child.layoutParams
        params.width = (width * zoom).toInt()
        child.layoutParams = params
        panX = ZoomMath.clampPan(-(width * zoom - width) / 2f, width * zoom, width.toFloat())
        child.translationX = panX
        onZoomCommitted?.invoke(zoom)
    }

    fun zoomIn() = zoomTo(zoom * 1.5f)

    fun zoomOut() = zoomTo(zoom / 1.5f)

    fun fit() = zoomTo(MIN_ZOOM)

    // ── touches ──────────────────────────────────────────────────────────────────────────────────────────────

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        scaler.onTouchEvent(ev)
        taps.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                lastY = ev.y
                panning = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> return true // two fingers: this is a pinch, the list must not scroll
            MotionEvent.ACTION_MOVE -> {
                if (scaler.isInProgress) return true
                if (zoom > MIN_ZOOM && ev.pointerCount == 1) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy)) {
                        panning = true
                        lastX = ev.x
                        lastY = ev.y
                        return true // sideways: this view moves the list, the list keeps up and down
                    }
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (panning && !scaler.isInProgress && ev.pointerCount == 1) {
                val dx = ev.x - lastX
                val dy = ev.y - lastY
                lastX = ev.x
                lastY = ev.y
                panX = ZoomMath.clampPan(panX + dx, contentWidth.toFloat(), width.toFloat())
                list.translationX = panX
                if (dy != 0f) list.scrollBy(0, -dy.toInt())
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // one finger stays: carry on from where it is, without a jump
                val remaining = if (ev.actionIndex == 0) 1 else 0
                if (remaining < ev.pointerCount) {
                    lastX = ev.getX(remaining)
                    lastY = ev.getY(remaining)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasPanning = panning
                panning = false
                if (wasPanning) onSettled?.invoke()
            }
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (childCount == 0 || w == 0) return
        // a turn of the phone: the list is as wide as the new width times the zoom
        val child = list
        val params = child.layoutParams
        params.width = if (zoom <= MIN_ZOOM) LayoutParams.MATCH_PARENT else (w * zoom).toInt()
        child.layoutParams = params
        panX = ZoomMath.clampPan(panX, w * zoom, w.toFloat())
        child.translationX = panX
        if (oldw != 0) onZoomCommitted?.invoke(zoom)
    }
}
