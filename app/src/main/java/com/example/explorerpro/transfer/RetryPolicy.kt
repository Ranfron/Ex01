// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

/**
 * When a failed job is tried again, and how long to wait first. In one place, so the rule is tested and not
 * spread across the queue. Fatal errors (such as a wrong PIN) are never retried.
 */
object RetryPolicy {

    const val MAX_ATTEMPTS = 4

    private val DELAYS_MS = longArrayOf(3_000L, 10_000L, 30_000L)

    /** [failedAttempt] counts from 1. */
    fun shouldRetry(failedAttempt: Int, error: Throwable): Boolean =
        failedAttempt < MAX_ATTEMPTS && error !is FatalJobError

    /** The wait before the next attempt. The waits grow, and the last one is kept after that. */
    fun delayBeforeRetry(failedAttempt: Int): Long = DELAYS_MS[(failedAttempt - 1).coerceIn(0, DELAYS_MS.lastIndex)]
}
