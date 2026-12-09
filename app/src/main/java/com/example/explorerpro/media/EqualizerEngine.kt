// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.media

import android.content.Context
import android.media.audiofx.Equalizer

/**
 * One equalizer for whatever is playing: a background song or a video. Android's own equalizer effect is attached
 * to the player's audio session, and the chosen preset or band levels are remembered between launches. A phone
 * without an equalizer simply leaves it off, and [isAvailable] says so.
 */
object EqualizerEngine {

    data class Band(val index: Int, val centerMilliHz: Int, val minLevel: Int, val maxLevel: Int, val level: Int)

    private const val PREFS = "equalizer"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PRESET = "preset"
    private const val KEY_LEVELS = "levels"

    private var equalizer: Equalizer? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Attaches to [sessionId] (a player's audio session) and applies the saved settings. Replaces any earlier one. */
    fun attach(context: Context, sessionId: Int) {
        release()
        if (sessionId <= 0) return
        val eq = try {
            Equalizer(0, sessionId)
        } catch (_: Exception) {
            return
        }
        equalizer = eq
        eq.enabled = enabled(context)
        val bands = eq.numberOfBands.toInt()
        val saved = EqualizerMath.decode(prefs(context).getString(KEY_LEVELS, null).orEmpty(), bands)
        if (saved != null) {
            val range = eq.bandLevelRange
            saved.forEachIndexed { band, level ->
                val clamped = EqualizerMath.clamp(level, range[0].toInt(), range[1].toInt())
                eq.setBandLevel(band.toShort(), clamped.toShort())
            }
        } else {
            val preset = prefs(context).getInt(KEY_PRESET, -1)
            if (preset >= 0 && preset < eq.numberOfPresets.toInt()) eq.usePreset(preset.toShort())
        }
    }

    fun isAvailable(): Boolean = equalizer != null

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        equalizer?.enabled = on
    }

    fun presets(): List<String> {
        val eq = equalizer ?: return emptyList()
        return (0 until eq.numberOfPresets.toInt()).map { eq.getPresetName(it.toShort()) }
    }

    /** The index of the preset in use, or -1 when the levels were set by hand. */
    fun currentPreset(context: Context): Int = prefs(context).getInt(KEY_PRESET, -1)

    fun bands(): List<Band> {
        val eq = equalizer ?: return emptyList()
        val range = eq.bandLevelRange
        return (0 until eq.numberOfBands.toInt()).map { i ->
            Band(
                index = i,
                centerMilliHz = eq.getCenterFreq(i.toShort()),
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                level = eq.getBandLevel(i.toShort()).toInt()
            )
        }
    }

    fun usePreset(context: Context, index: Int) {
        val eq = equalizer ?: return
        eq.usePreset(index.toShort())
        prefs(context).edit().putInt(KEY_PRESET, index).remove(KEY_LEVELS).apply()
    }

    fun setBand(context: Context, band: Int, level: Int) {
        val eq = equalizer ?: return
        val range = eq.bandLevelRange
        val clamped = EqualizerMath.clamp(level, range[0].toInt(), range[1].toInt())
        eq.setBandLevel(band.toShort(), clamped.toShort())
        val levels = bands().map { it.level }
        prefs(context).edit()
            .putInt(KEY_PRESET, -1)
            .putString(KEY_LEVELS, EqualizerMath.encode(levels))
            .apply()
    }

    fun release() {
        equalizer?.release()
        equalizer = null
    }
}
