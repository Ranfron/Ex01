// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.media

/** Equalizer arithmetic with no Android code in it, so it is unit tested on the JVM. */
object EqualizerMath {

    /** Android reports a band's centre in milliHertz: 60000 becomes "60 Hz", 14000000 becomes "14 kHz". */
    fun label(centerMilliHz: Int): String {
        val hz = centerMilliHz / 1000
        return if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz"
    }

    fun clamp(level: Int, min: Int, max: Int): Int = level.coerceIn(min, max)

    fun encode(levels: List<Int>): String = levels.joinToString(",")

    /** The saved band levels, or null when the text is empty, broken, or from a phone with a different number of bands. */
    fun decode(text: String, bands: Int): List<Int>? {
        if (text.isBlank()) return null
        val parts = text.split(",").map { it.trim().toIntOrNull() ?: return null }
        return if (parts.size == bands) parts else null
    }
}
