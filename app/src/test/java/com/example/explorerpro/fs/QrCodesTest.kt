// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodesTest {

    @Test
    fun aCodeMadeHereIsReadBackExactly() {
        val text = "https://example.com/hello?x=1"
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 300, 300)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h) { i ->
            if (matrix.get(i % w, i / w)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        assertEquals(text, QrCodes.read(w, h, pixels))
    }

    @Test
    fun aPictureWithoutACodeGivesNull() {
        val pixels = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        assertNull(QrCodes.read(100, 100, pixels))
    }
}
