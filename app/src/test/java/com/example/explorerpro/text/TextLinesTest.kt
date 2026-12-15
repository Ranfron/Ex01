package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextLinesTest {

    private val text = "alpha\nbeta\n\ngamma"

    @Test
    fun theOffsetWhereALineStarts() {
        assertEquals(0, TextLines.offsetOfLine(text, 1))
        assertEquals(6, TextLines.offsetOfLine(text, 2))
        assertEquals(11, TextLines.offsetOfLine(text, 3))
        assertEquals(12, TextLines.offsetOfLine(text, 4))
    }

    @Test
    fun aLineNumberPastTheEndGoesToTheLastLine() {
        assertEquals(12, TextLines.offsetOfLine(text, 99))
        assertEquals(0, TextLines.offsetOfLine(text, 0))
        assertEquals(0, TextLines.offsetOfLine(null, 5))
    }

    @Test
    fun lineAndColumnOfAnOffset() {
        assertEquals(1 to 1, TextLines.lineColumn(text, 0))
        assertEquals(1 to 4, TextLines.lineColumn(text, 3))
        assertEquals(2 to 1, TextLines.lineColumn(text, 6))
        assertEquals(4 to 1, TextLines.lineColumn(text, 12))
        assertEquals(4 to 6, TextLines.lineColumn(text, 999))
    }

    @Test
    fun countingLines() {
        assertEquals(4, TextLines.lineCount(text))
        assertEquals(1, TextLines.lineCount(""))
        assertEquals(2, TextLines.lineCount("a\n"))
    }
}
