// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.content.Context

/**
 * Playback choices that survive a restart: the speed for videos and for songs, and the place where each
 * video or song was left.
 */
object PlaybackSettings {

    /** The speeds offered to the person, slowest first. */
    val SPEEDS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)

    private const val PREFS = "playback"
    private const val VIDEO_SPEED = "speed.video"
    private const val MUSIC_SPEED = "speed.music"
    private const val POSITION = "pos:"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun videoSpeed(context: Context): Float = prefs(context).getFloat(VIDEO_SPEED, 1f)

    fun setVideoSpeed(context: Context, value: Float) {
        prefs(context).edit().putFloat(VIDEO_SPEED, value).apply()
    }

    fun musicSpeed(context: Context): Float = prefs(context).getFloat(MUSIC_SPEED, 1f)

    fun setMusicSpeed(context: Context, value: Float) {
        prefs(context).edit().putFloat(MUSIC_SPEED, value).apply()
    }

    /** Milliseconds to carry on from, or 0 when there is nothing to carry on from. */
    fun resumeAt(context: Context, path: String): Int = prefs(context).getInt(POSITION + path, 0)

    fun saveResume(context: Context, path: String, ms: Int) {
        prefs(context).edit().putInt(POSITION + path, ms).apply()
    }

    fun clearResume(context: Context, path: String) {
        prefs(context).edit().remove(POSITION + path).apply()
    }

    /** "0.5", "1", "1.25": a speed the way people read it. */
    fun label(speed: Float): String = if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()
}
