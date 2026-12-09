// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ColorMathTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun theAverageOfTwoColoursIsTheirMiddle() {
        assertEquals(argb(100, 100, 100), ColorMath.average(intArrayOf(argb(0, 0, 0), argb(200, 200, 200))))
    }

    @Test
    fun theAverageOfNothingIsBlack() {
        assertEquals(argb(0, 0, 0), ColorMath.average(IntArray(0)))
    }

    @Test
    fun aMixStartsAtOneColourAndEndsAtTheOther() {
        assertEquals(argb(0, 0, 0), ColorMath.mix(argb(0, 0, 0), argb(200, 200, 200), 0f))
        assertEquals(argb(200, 200, 200), ColorMath.mix(argb(0, 0, 0), argb(200, 200, 200), 1f))
        assertEquals(argb(100, 100, 100), ColorMath.mix(argb(0, 0, 0), argb(200, 200, 200), 0.5f))
    }
}
