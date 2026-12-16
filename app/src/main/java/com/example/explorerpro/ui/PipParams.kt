// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

/** The shape of the picture-in-picture window. Android refuses a window wider than 2.39 : 1 or taller than 1 : 2.39. */
object PipParams {

    private const val LIMIT = 2.39

    /** Width and height of the window for a video of [width] x [height]; 16 : 9 when the size is not known yet. */
    fun ratio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val r = width.toDouble() / height
        return when {
            r > LIMIT -> 239 to 100
            r < 1 / LIMIT -> 100 to 239
            else -> width to height
        }
    }
}
