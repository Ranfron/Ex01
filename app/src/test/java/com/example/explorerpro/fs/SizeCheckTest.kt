// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeCheckTest {

    @Test
    fun anUnknownSizeIsUnverifiedNotAFailure() {
        assertEquals(SizeCheck.Verdict.UNVERIFIED, SizeCheck.verdict(10L, null))
        assertEquals(SizeCheck.Verdict.UNVERIFIED, SizeCheck.verdict(10L, -1L))
    }

    @Test
    fun aMatchingSizeIsVerified() {
        assertEquals(SizeCheck.Verdict.VERIFIED, SizeCheck.verdict(10L, 10L))
    }

    @Test
    fun aDifferentKnownSizeIsAMismatch() {
        assertEquals(SizeCheck.Verdict.MISMATCH, SizeCheck.verdict(10L, 7L))
    }
}
