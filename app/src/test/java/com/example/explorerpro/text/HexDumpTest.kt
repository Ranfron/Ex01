package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HexDumpTest {

    private val bytes = "Hello world\n".toByteArray() + byteArrayOf(0, 0x7f, 0xff.toByte(), 0x41)

    @Test
    fun aFullRowHasOffsetHexAndCharacters() {
        assertEquals(
            "00000010  48 65 6C 6C 6F 20 77 6F  72 6C 64 0A 00 7F FF 41  |Hello world....A|",
            HexDump.row(0x10, bytes, 16)
        )
    }

    @Test
    fun aShortLastRowKeepsTheCharactersAligned() {
        val short = HexDump.row(32, bytes, 3)
        assertEquals("00000020  48 65 6C                                          |Hel|", short)
        assertEquals(HexDump.row(0, bytes, 16).indexOf('|'), short.indexOf('|'))
    }

    @Test
    fun aNarrowRowHas8Bytes() {
        assertEquals("00000008  48 65 6C 6C 6F 20 77 6F  |Hello wo|", HexDump.row(8, bytes, 0, 8, 8))
        assertEquals("00000010  72 6C 64 0A              |rld.|", HexDump.row(16, bytes, 8, 4, 8))
    }

    @Test
    fun offsetsBeyondFourGigabytesGetMoreDigits() {
        assertEquals(true, HexDump.row(0x1_0000_0000L, bytes, 1).startsWith("100000000  48"))
    }

    @Test
    fun anOffsetIsHexWithOrWithoutThePrefixAndNeverNegative() {
        assertEquals(8000L, HexDump.parseOffset("1F40"))
        assertEquals(8000L, HexDump.parseOffset("0x1f40"))
        assertEquals(255L, HexDump.parseOffset(" ff "))
        assertNull(HexDump.parseOffset(""))
        assertNull(HexDump.parseOffset("xyz"))
        assertNull(HexDump.parseOffset("-1"))
        assertNull(HexDump.parseOffset("+1"))
    }
}
