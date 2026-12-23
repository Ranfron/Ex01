// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Finds pictures that look alike, even when they differ in size or were saved again. Each picture is shrunk to
 * 8 by 8 grey squares. Every square becomes one bit: brighter than the average or not. Pictures whose 64 bits
 * differ in only a few places are shown together.
 */
object SimilarImages {

    /** Pictures whose hashes differ in at most this many bits (out of 64) are treated as similar. */
    const val DEFAULT_DISTANCE = 5

    /** The 64 brightness values (0 to 255, row by row) become one 64-bit hash. */
    fun averageHash(pixels: IntArray): Long {
        require(pixels.size == 64) { "a hash needs exactly 64 pixels" }
        val mean = pixels.sum() / 64
        var hash = 0L
        for (i in 0 until 64) {
            if (pixels[i] > mean) hash = hash or (1L shl i)
        }
        return hash
    }

    /** How many bits differ. 0 means the same picture. */
    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /**
     * Groups the files whose hashes lie within [maxDistance] of each other. A file joins the first group it
     * matches and is never listed twice. Groups with only one file are left out.
     */
    fun groups(hashes: List<Pair<File, Long>>, maxDistance: Int = DEFAULT_DISTANCE): List<List<File>> {
        val used = BooleanArray(hashes.size)
        val result = ArrayList<List<File>>()
        for (i in hashes.indices) {
            if (used[i]) continue
            val group = arrayListOf(hashes[i].first)
            used[i] = true
            for (j in i + 1 until hashes.size) {
                if (!used[j] && distance(hashes[i].second, hashes[j].second) <= maxDistance) {
                    group.add(hashes[j].first)
                    used[j] = true
                }
            }
            if (group.size > 1) result.add(group)
        }
        return result
    }

    /**
     * [groups], one picture at a time, so groups can be shown while pictures are still being looked at. Adding the pictures
     * one by one gives the same groups as [groups] over the whole list, listed in the order they were formed, so a list on
     * screen only grows.
     */
    class Grouper(private val maxDistance: Int = DEFAULT_DISTANCE) {
        private val firstHashes = ArrayList<Long>()
        private val sets = ArrayList<MutableList<File>>()
        private val formed = ArrayList<Int>() // the sets with two or more pictures, in the order they got the second

        /** Adds a picture. True when it joined an earlier one, so [groups] changed. */
        fun add(file: File, hash: Long): Boolean {
            for (i in firstHashes.indices) {
                if (distance(firstHashes[i], hash) <= maxDistance) {
                    sets[i].add(file)
                    if (sets[i].size == 2) formed.add(i)
                    return true
                }
            }
            firstHashes.add(hash)
            sets.add(mutableListOf(file))
            return false
        }

        /** A copy of the groups so far. */
        fun groups(): List<List<File>> = formed.map { ArrayList(sets[it]) }
    }

    /** Reads a picture and hashes it, the right way up. Null when the file cannot be read as a picture. */
    fun hashOf(file: File): Long? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        var small = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
        // a camera photo carries its turn in the EXIF data, a copy sent through a chat app has it in the pixels
        val turn = ImageTools.orientationOf(file.path)
        if (turn > 1) { // 0 = not said, 1 = upright
            val turned = Bitmap.createBitmap(small, 0, 0, 8, 8, ImageTools.orientationMatrix(turn), false)
            if (turned !== small && small !== bitmap) small.recycle()
            small = turned
        }
        val row = IntArray(64)
        small.getPixels(row, 0, 8, 0, 0, 8, 8)
        val luminance = IntArray(64) { i ->
            val c = row[i]
            (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
        }
        if (small !== bitmap) small.recycle()
        bitmap.recycle()
        return averageHash(luminance)
    }
}
