// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.ReaderException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** Reads a QR code from pixels. No Android code in here, so the round trip is tested on the JVM. */
object QrCodes {

    /** The text of the first code found in the picture, or null when there is none. [argb] holds width*height pixels. */
    fun read(width: Int, height: Int, argb: IntArray): String? {
        if (width <= 0 || height <= 0 || argb.size < width * height) return null
        val source = RGBLuminanceSource(width, height, argb)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return try {
            MultiFormatReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
        } catch (e: ReaderException) {
            null
        }
    }
}
