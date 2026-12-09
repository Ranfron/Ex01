// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptGuardTest {

    @Test
    fun locksAfterFiveWrongPinsAndUnlocksWhenTheTimeIsUp() {
        var now = 0L
        val guard = AttemptGuard(maxFailures = 5, lockMillis = 1_000L, clock = { now })
        repeat(4) { assertFalse(guard.failed("10.0.0.2")) }
        assertTrue(guard.failed("10.0.0.2"))
        assertEquals(1_000L, guard.lockedFor("10.0.0.2"))
        assertEquals(0L, guard.lockedFor("10.0.0.9"))
        now = 1_000L
        assertEquals(0L, guard.lockedFor("10.0.0.2"))
    }

    @Test
    fun aCorrectPinClearsTheCount() {
        val guard = AttemptGuard(maxFailures = 3, lockMillis = 1_000L, clock = { 0L })
        guard.failed("a")
        guard.failed("a")
        guard.succeeded("a")
        assertFalse(guard.failed("a"))
        assertFalse(guard.failed("a"))
        assertEquals(0L, guard.lockedFor("a"))
    }
}
