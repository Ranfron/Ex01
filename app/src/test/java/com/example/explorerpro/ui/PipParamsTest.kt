// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PipParamsTest {

    @Test
    fun anOrdinaryVideoKeepsItsShape() {
        assertEquals(1920 to 1080, PipParams.ratio(1920, 1080))
        assertEquals(1080 to 1920, PipParams.ratio(1080, 1920))
    }

    @Test
    fun anUnknownSizeIsSixteenByNine() {
        assertEquals(16 to 9, PipParams.ratio(0, 0))
        assertEquals(16 to 9, PipParams.ratio(-1, 720))
    }

    @Test
    fun aVideoThatIsTooWideOrTooTallIsHeldToTheLimit() {
        assertEquals(239 to 100, PipParams.ratio(5000, 1000))
        assertEquals(100 to 239, PipParams.ratio(1000, 5000))
        assertEquals(2000 to 1000, PipParams.ratio(2000, 1000)) // wide, but inside the limit
    }
}
