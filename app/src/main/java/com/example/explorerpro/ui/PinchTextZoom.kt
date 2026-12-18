// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/**
 * Two fingers moving apart make the text of a viewer bigger, moving together make it smaller. The size follows the fingers
 * smoothly but is only applied when it has changed by a visible amount (laying out a long text is not free), and once more,
 * exactly, when the fingers lift ([onEnd] is the place to save it).
 *
 * Give every touch event of the view to [onTouch]: while it returns true the pinch is in progress, and the view must not
 * scroll, select or click with those events.
 */
class PinchTextZoom(
    context: Context,
    private val min: Float,
    private val max: Float,
    var size: Float,
    private val apply: (Float) -> Unit,
    private val onEnd: (Float) -> Unit = {}
) {
    private var applied = size

    private val detector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            size = ZoomMath.nextTextSize(size, detector.scaleFactor, min, max)
            if (ZoomMath.worthApplying(applied, size)) {
                applied = size
                apply(size)
            }
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (applied != size) {
                applied = size
                apply(size)
            }
            onEnd(size)
        }
    })

    /** True while two fingers are pinching. */
    val active: Boolean get() = detector.isInProgress

    fun onTouch(event: MotionEvent): Boolean {
        detector.onTouchEvent(event)
        return detector.isInProgress
    }

    /** The size was set from outside (the menu): the next pinch starts from it. */
    fun set(newSize: Float) {
        size = newSize
        applied = newSize
    }
}
