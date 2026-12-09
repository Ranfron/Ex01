// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import kotlin.math.roundToInt

/** Colour arithmetic on ARGB values. It has no Android code in it, so it is unit tested on the JVM. */
object ColorMath {

    /** Fully opaque alpha, as the top byte of an ARGB value. */
    private const val OPAQUE = -16777216

    /** The average of the colours in [argb], as one opaque colour. An empty list gives black. */
    fun average(argb: IntArray): Int {
        if (argb.isEmpty()) return OPAQUE
        var r = 0L
        var g = 0L
        var b = 0L
        for (c in argb) {
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        val n = argb.size
        return OPAQUE or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }

    /** Blends two colours. [t] = 0 gives [a], [t] = 1 gives [b], and values in between mix them. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * k).roundToInt()
        }
        return OPAQUE or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
