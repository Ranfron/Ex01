// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaInfoTest {

    @Test
    fun durationsShowMinutesAndHoursOnlyWhenNeeded() {
        assertEquals("1:05", MediaInfo.duration(65_000L))
        assertEquals("1:02:05", MediaInfo.duration(3_725_000L))
        assertEquals("0:00", MediaInfo.duration(0L))
    }

    @Test
    fun aQuarterTurnSwapsTheResolution() {
        assertEquals("1920 × 1080", MediaInfo.resolution(1920, 1080, 0))
        assertEquals("1080 × 1920", MediaInfo.resolution(1920, 1080, 90))
        assertEquals("1080 × 1920", MediaInfo.resolution(1920, 1080, 270))
        assertEquals("1920 × 1080", MediaInfo.resolution(1920, 1080, 180))
    }

    @Test
    fun bitRatesUseTheRightUnit() {
        assertEquals("1.5 Mbps", MediaInfo.bitRate(1_500_000L))
        assertEquals("128 kbps", MediaInfo.bitRate(128_000L))
        assertEquals("900 bps", MediaInfo.bitRate(900L))
    }
}
