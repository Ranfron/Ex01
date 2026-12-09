// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SimilarImagesTest {

    @Test
    fun brighterSquaresGetABitAndTheRestDoNot() {
        val pixels = IntArray(64) { if (it < 32) 200 else 10 }
        assertEquals((1L shl 32) - 1, SimilarImages.averageHash(pixels))
    }

    @Test
    fun aFlatPictureHashesToZero() {
        assertEquals(0L, SimilarImages.averageHash(IntArray(64) { 128 }))
    }

    @Test
    fun distanceCountsDifferentBits() {
        assertEquals(2, SimilarImages.distance(0b1011L, 0b0001L))
        assertEquals(0, SimilarImages.distance(42L, 42L))
    }

    @Test
    fun onlyClosePicturesAreGrouped() {
        val a = File("a.jpg")
        val b = File("b.jpg")
        val c = File("c.jpg")
        // c differs from a in all 64 bits and from b in 63, far beyond the distance of 2 (a bit pattern with
        // a single set bit, such as 1L shl 40, would be only 1 bit away from a and would join the group)
        val hashes = listOf(a to 0L, b to 1L, c to -1L)
        assertEquals(listOf(listOf(a, b)), SimilarImages.groups(hashes, maxDistance = 2))
    }

    @Test
    fun aPictureIsNeverListedTwice() {
        val a = File("a.jpg")
        val b = File("b.jpg")
        val c = File("c.jpg")
        val groups = SimilarImages.groups(listOf(a to 0L, b to 0L, c to 0L), maxDistance = 0)
        assertEquals(1, groups.size)
        assertTrue(groups.single().containsAll(listOf(a, b, c)))
    }
}
