// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnixModeTest {

    @Test
    fun octalHasFourDigitsAndIgnoresTheFileType() {
        assertEquals("0755", UnixMode.octal(493))
        assertEquals("0644", UnixMode.octal(0x81A4)) // a regular file, 0100644
        assertEquals("4755", UnixMode.octal(2541)) // setuid
    }

    @Test
    fun rwxLettersAndSpecialBits() {
        assertEquals("rw-r--r--", UnixMode.rwx(420))
        assertEquals("rwxr-xr-x", UnixMode.rwx(493))
        assertEquals("rwsr-xr-x", UnixMode.rwx(2541)) // setuid with execute
        assertEquals("rwSr--r--", UnixMode.rwx(2048 + 420)) // setuid without execute
        assertEquals("rwxrwxrwt", UnixMode.rwx(1023)) // 01777, sticky
    }

    @Test
    fun fileTypeLetter() {
        assertEquals('d', UnixMode.typeChar(0x41ED))
        assertEquals('-', UnixMode.typeChar(0x81A4))
        assertEquals('l', UnixMode.typeChar(0xA1FF))
    }

    @Test
    fun checksRoundTripAndSpecialBitsAreKept() {
        assertEquals(420, UnixMode.fromChecks(UnixMode.toChecks(420)))
        assertArrayEquals(
            booleanArrayOf(true, true, false, true, false, false, true, false, false),
            UnixMode.toChecks(420)
        )
        assertEquals(2048, UnixMode.specialBits(2541))
        assertEquals(0, UnixMode.specialBits(493))
    }

    @Test
    fun octalTextIsParsedStrictly() {
        assertEquals(420, UnixMode.parseOctal("644"))
        assertEquals(493, UnixMode.parseOctal(" 0755\n"))
        assertNull(UnixMode.parseOctal("9"))
        assertNull(UnixMode.parseOctal("75"))
        assertNull(UnixMode.parseOctal("12345"))
        assertNull(UnixMode.parseOctal("rwx"))
        assertNull(UnixMode.parseOctal(""))
    }

    @Test
    fun theRootCommandQuotesThePath() {
        assertEquals("chmod 0644 '/sdcard/a b'", UnixMode.chmodCommand("/sdcard/a b", "0644", false))
        assertEquals("chmod -R 0755 '/sdcard/dir'", UnixMode.chmodCommand("/sdcard/dir", "0755", true))
        assertEquals("'it'\\''s'", UnixMode.quote("it's"))
    }
}
