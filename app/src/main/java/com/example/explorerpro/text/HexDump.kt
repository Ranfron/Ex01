// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/** Formats bytes the way hex editors do: offset, 16 bytes in hex (in two groups of 8), then the characters. */
object HexDump {
    const val WIDTH = 16

    private const val DIGITS = "0123456789ABCDEF"

    /** One row for the first [count] bytes of [data], which start at [offset] in the file. */
    fun row(offset: Long, data: ByteArray, count: Int): String = row(offset, data, 0, count, WIDTH)

    /**
     * A row of [width] bytes (16 on wide screens, 8 on narrow ones). The [count] bytes of this row start at
     * [from] in [data]; a short last row is padded so that the characters line up with the rows above.
     */
    fun row(offset: Long, data: ByteArray, from: Int, count: Int, width: Int): String {
        val sb = StringBuilder(80)
        val off = java.lang.Long.toHexString(offset).uppercase().padStart(8, '0')
        sb.append(off).append("  ")
        for (i in 0 until width) {
            if (i < count) {
                val b = data[from + i].toInt() and 0xff
                sb.append(DIGITS[b shr 4]).append(DIGITS[b and 15])
            } else {
                sb.append("  ")
            }
            sb.append(' ')
            if (width == WIDTH && i == 7) sb.append(' ')
        }
        sb.append(" |")
        for (i in 0 until count) sb.append(printable(data[from + i]))
        sb.append('|')
        return sb.toString()
    }

    private fun printable(b: Byte): Char {
        val c = b.toInt() and 0xff
        return if (c in 32..126) c.toChar() else '.'
    }

    /** "1F40", "0x1F40" and "1f40" all mean 8000; anything else is null. */
    fun parseOffset(text: String): Long? {
        var t = text.trim().lowercase()
        if (t.startsWith("0x")) t = t.substring(2)
        // digits only: toLongOrNull would also accept a "-" or "+" sign
        if (t.isEmpty() || t.length > 15 || !t.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return t.toLongOrNull(16)
    }
}
