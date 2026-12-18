// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.util.AttributeSet
import android.text.Selection
import android.text.Spannable
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Wraps a scrolling view (a ScrollView, a ListView) so that a pinch changes the text size: [pinch] sees every touch before
 * the child does. While two fingers pinch, the child is told the touch is over and sees nothing more until the fingers lift,
 * so nothing scrolls, selects or opens by accident. With no [pinch] it passes everything through.
 */
class PinchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var pinch: PinchTextZoom? = null

    /** A selectable text inside: the part that is selected is still selected after a pinch. */
    var selectionTarget: TextView? = null
    private var pinching = false
    private var selStart = -1
    private var selEnd = -1

    private fun rememberSelection() {
        val tv = selectionTarget
        selStart = tv?.selectionStart ?: -1
        selEnd = tv?.selectionEnd ?: -1
    }

    private fun restoreSelection() {
        val tv = selectionTarget ?: return
        val text = tv.text as? Spannable ?: return
        if (selStart >= 0 && selEnd > selStart && selEnd <= text.length &&
            (tv.selectionStart != selStart || tv.selectionEnd != selEnd)
        ) {
            Selection.setSelection(text, selStart, selEnd)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val zoom = pinch ?: return super.dispatchTouchEvent(ev)
        if (zoom.onTouch(ev)) {
            if (!pinching) {
                pinching = true
                rememberSelection()
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            return true
        }
        if (pinching) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
                restoreSelection()
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }
}
