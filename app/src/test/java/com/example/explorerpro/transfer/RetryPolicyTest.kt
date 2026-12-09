// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RetryPolicyTest {

    @Test
    fun retriesUntilTheLastAttempt() {
        assertTrue(RetryPolicy.shouldRetry(1, IOException("connection reset")))
        assertTrue(RetryPolicy.shouldRetry(3, IOException("connection reset")))
        assertFalse(RetryPolicy.shouldRetry(RetryPolicy.MAX_ATTEMPTS, IOException("connection reset")))
    }

    @Test
    fun neverRetriesAFatalError() {
        assertFalse(RetryPolicy.shouldRetry(1, FatalJobError("wrong PIN")))
    }

    @Test
    fun theWaitsGrowAndThenStayTheSame() {
        assertEquals(3_000L, RetryPolicy.delayBeforeRetry(1))
        assertEquals(10_000L, RetryPolicy.delayBeforeRetry(2))
        assertEquals(30_000L, RetryPolicy.delayBeforeRetry(3))
        assertEquals(30_000L, RetryPolicy.delayBeforeRetry(9))
    }
}
