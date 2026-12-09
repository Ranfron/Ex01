// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BatchCopyTest {

    @Test
    fun whenEveryItemSucceedsNothingIsLeftOver() {
        val report = BatchCopy.run(listOf("a", "b"), { false }) { ItemResult.Verified(it) }
        assertEquals(listOf("a", "b"), report.verified)
        assertTrue(report.failed.isEmpty())
        assertTrue(report.notStarted.isEmpty())
        assertTrue(!report.cancelled)
    }

    @Test
    fun aFailureDoesNotStopTheOtherItems() {
        val report = BatchCopy.run(listOf("a", "b", "c"), { false }) { x ->
            if (x == "b") ItemResult.Failed(x, "disk full") else ItemResult.Verified(x)
        }
        assertEquals(listOf("a", "c"), report.verified)
        assertEquals("b", report.failed[0].item)
        assertEquals("disk full", report.failed[0].reason)
    }

    @Test
    fun anExceptionBecomesAFailureAndTheRestStillRun() {
        val report = BatchCopy.run(listOf("a", "b"), { false }) { x ->
            if (x == "a") throw IOException("boom") else ItemResult.Verified(x)
        }
        assertEquals(listOf("b"), report.verified)
        assertEquals("boom", report.failed[0].reason)
    }

    @Test
    fun unverifiedItemsAreKeptApartFromVerifiedOnes() {
        val report = BatchCopy.run(listOf("a", "b"), { false }) { x ->
            if (x == "a") ItemResult.Unverified(x) else ItemResult.Verified(x)
        }
        assertEquals(listOf("a"), report.unverified)
        assertEquals(listOf("b"), report.verified)
    }

    @Test
    fun cancellationStopsAndLeavesTheRestNotStarted() {
        var stop = false
        val report = BatchCopy.run(listOf("a", "b", "c"), { stop }) { x ->
            stop = true
            ItemResult.Verified(x)
        }
        assertEquals(listOf("a"), report.verified)
        assertEquals(listOf("b", "c"), report.notStarted)
        assertTrue(report.cancelled)
    }
}
