// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class CopyMathTest {

    @Test
    fun percentIsWholeAndInsideZeroToHundred() {
        assertEquals(0, CopyMath.percent(0L, 100L))
        assertEquals(50, CopyMath.percent(50L, 100L))
        assertEquals(100, CopyMath.percent(100L, 100L))
        assertEquals(100, CopyMath.percent(200L, 100L))
    }

    @Test
    fun emptyTotalDoesNotDivideByZero() {
        assertEquals(0, CopyMath.percent(0L, 0L))
    }
}
