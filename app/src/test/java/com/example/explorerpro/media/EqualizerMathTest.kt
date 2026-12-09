// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EqualizerMathTest {

    @Test
    fun bandCentresReadAsHertzOrKilohertz() {
        assertEquals("60 Hz", EqualizerMath.label(60_000))
        assertEquals("1 kHz", EqualizerMath.label(1_000_000))
        assertEquals("14 kHz", EqualizerMath.label(14_000_000))
    }

    @Test
    fun levelsStayInsideTheRange() {
        assertEquals(-1500, EqualizerMath.clamp(-3000, -1500, 1500))
        assertEquals(1500, EqualizerMath.clamp(3000, -1500, 1500))
        assertEquals(200, EqualizerMath.clamp(200, -1500, 1500))
    }

    @Test
    fun savedLevelsRoundTripButAWrongCountIsIgnored() {
        val text = EqualizerMath.encode(listOf(100, -200, 0, 300, -100))
        assertEquals(listOf(100, -200, 0, 300, -100), EqualizerMath.decode(text, 5))
        assertNull(EqualizerMath.decode(text, 3))
        assertNull(EqualizerMath.decode("", 5))
        assertNull(EqualizerMath.decode("1,two,3", 3))
    }
}
