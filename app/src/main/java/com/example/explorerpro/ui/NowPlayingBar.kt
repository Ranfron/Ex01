// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.explorerpro.R
import com.example.explorerpro.media.MusicHub
import com.example.explorerpro.media.MusicService
import com.example.explorerpro.util.ColorMath
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch

/**
 * A slim bar at the bottom of the main screen while a song plays in the background. It shows the cover, the
 * title and the artist, and has play / pause and next. Its colour comes from the cover, so each song has its own.
 */
object NowPlayingBar {

    /** Adds the bar to the end of [container]. It stays hidden until a song plays in the background. */
    fun attach(activity: AppCompatActivity, container: LinearLayout) {
        val bar = LayoutInflater.from(activity).inflate(R.layout.view_now_playing, container, false)
        val margin = (12 * activity.resources.displayMetrics.density).toInt()
        container.addView(
            bar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(margin, 0, margin, margin) }
        )
        val cover: ImageView = bar.findViewById(R.id.ivNowCover)
        val title: TextView = bar.findViewById(R.id.tvNowTitle)
        val artist: TextView = bar.findViewById(R.id.tvNowArtist)
        val play: ImageButton = bar.findViewById(R.id.btnNowPlay)
        val next: ImageButton = bar.findViewById(R.id.btnNowNext)

        // A floating glass card with a turning record; swipe it to change songs.
        val px = activity.resources.displayMetrics.density
        fun rounded() = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 28 * px }
        bar.background = rounded().apply { setColor(android.graphics.Color.WHITE) }
        bar.foreground = rounded().apply { setStroke(2, 0x40FFFFFF) }
        bar.elevation = 10 * px
        cover.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setOval(0, 0, view.width, view.height)
        }
        cover.clipToOutline = true
        val spin = android.animation.ObjectAnimator.ofFloat(cover, View.ROTATION, 0f, 360f)
        spin.duration = 9000L
        spin.repeatCount = android.animation.ValueAnimator.INFINITE
        spin.interpolator = android.view.animation.LinearInterpolator()
        spin.start()
        spin.pause()
        bar.setOnTouchListener(SwipeSteps { direction -> send(activity, if (direction > 0) MusicService.ACTION_NEXT else MusicService.ACTION_PREVIOUS) })
        Effects.press(play)
        Effects.press(next)
        play.setOnClickListener { send(activity, MusicService.ACTION_TOGGLE) }
        next.setOnClickListener { send(activity, MusicService.ACTION_NEXT) }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                MusicHub.state.collect { state ->
                    bar.visibility = if (state.active) View.VISIBLE else View.GONE
                    if (!state.active) return@collect
                    val art = state.cover
                    if (state.playing) spin.resume() else spin.pause()
                    title.text = state.title
                    artist.text = state.artist.ifEmpty {
                        activity.getString(R.string.music_position, state.index + 1, state.count)
                    }
                    if (art != null) cover.setImageBitmap(art) else cover.setImageResource(R.drawable.ic_audio)
                    play.setImageResource(if (state.playing) R.drawable.ic_media_pause else R.drawable.ic_media_play)
                    play.contentDescription = activity.getString(
                        if (state.playing) R.string.music_pause else R.string.music_play
                    )
                    ViewCompat.setBackgroundTintList(bar, ColorStateList.valueOf(tintFor(bar, art)))
                }
            }
        }
    }

    /** The surface colour, lightly mixed with the average colour of the cover. */
    private fun tintFor(bar: View, art: Bitmap?): Int {
        val surface = MaterialColors.getColor(bar, com.google.android.material.R.attr.colorSurfaceContainerHigh)
        if (art == null) return surface
        val small = Bitmap.createScaledBitmap(art, 8, 8, true)
        val pixels = IntArray(64)
        small.getPixels(pixels, 0, 8, 0, 0, 8, 8)
        if (small !== art) small.recycle()
        return ColorMath.mix(surface, ColorMath.average(pixels), 0.4f)
    }

    private fun send(activity: AppCompatActivity, action: String) {
        activity.startService(Intent(activity, MusicService::class.java).setAction(action))
    }
}
