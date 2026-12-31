package com.example.explorerpro.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.LayoutAnimationController
import android.view.animation.TranslateAnimation
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import java.util.Collections
import java.util.WeakHashMap

/** Gives every other screen the same motion: lists rise in and bounce, rows and cards spring. */
object Polish : Application.ActivityLifecycleCallbacks {
    private val done: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())

    override fun onActivityStarted(activity: Activity) {
        // The main screen has its own motion, and a zoomable PDF must not be shifted.
        if (activity is MainActivity || activity is PdfViewerActivity || !done.add(activity)) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        walk(content)
        // Not behind pictures, video or text being read or typed.
        val name = activity.javaClass.simpleName
        if (listOf("Viewer", "Player", "Editor", "Terminal", "Hex", "Lock", "Cast", "Qr").none { it in name }) {
            val height = (380 * activity.resources.displayMetrics.density).toInt()
            content.addView(HomePages.Glow(activity), 0, ViewGroup.LayoutParams(-1, height))
        }
    }

    private fun walk(view: View) {
        if (view is RecyclerView) {
            list(view)
            return
        }
        if (view is MaterialCardView) {
            val accent = com.google.android.material.color.MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary)
            view.strokeWidth = 2
            view.strokeColor = androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x55)
            if (view.hasOnClickListeners()) Effects.press(view)
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
    }

    private fun list(view: RecyclerView) {
        view.edgeEffectFactory = BounceEdges()
        val rise = AnimationSet(true)
        rise.addAnimation(AlphaAnimation(0f, 1f))
        rise.addAnimation(TranslateAnimation(
            Animation.ABSOLUTE, 0f, Animation.ABSOLUTE, 0f,
            Animation.RELATIVE_TO_SELF, 0.35f, Animation.RELATIVE_TO_SELF, 0f))
        rise.duration = 260L
        view.layoutAnimation = LayoutAnimationController(rise, 0.08f)
        view.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(child: View) {
                if (child.hasOnClickListeners()) Effects.press(child)
            }

            override fun onChildViewDetachedFromWindow(child: View) = Unit
        })
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
