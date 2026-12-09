// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageInfoTest {

    @Test
    fun exposuresShorterThanASecondAreFractions() {
        assertEquals("1/125 s", ImageInfo.exposureText(0.008))
        assertEquals("2.0 s", ImageInfo.exposureText(2.0))
    }

    @Test
    fun apertureAndFocalLengthAreShort() {
        assertEquals("f/1.8", ImageInfo.apertureText(1.8))
        assertEquals("26 mm", ImageInfo.focalText(25.6))
    }

    @Test
    fun coordinatesNameTheHemispheres() {
        assertEquals("48.8584° N, 2.2945° E", ImageInfo.coordinates(48.8584, 2.2945))
        assertEquals("33.8600° S, 151.2000° W", ImageInfo.coordinates(-33.86, -151.2))
    }

    @Test
    fun mapQueryUsesAPointForTheMapsApp() {
        assertEquals("48.858400,2.294500", ImageInfo.mapQuery(48.8584, 2.2945))
    }

    @Test
    fun exifDatesBecomeReadable() {
        assertEquals("2024-05-01 10:20", ImageInfo.prettyTaken("2024:05:01 10:20:30"))
        assertEquals("not a date", ImageInfo.prettyTaken("not a date"))
    }
}
