// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.share

/**
 * Counts wrong PINs per sender address. After [maxFailures] wrong PINs from one address, that address is
 * refused for [lockMillis]. A correct PIN clears its count. Every call is synchronized, so the HTTP threads
 * can share one guard.
 */
class AttemptGuard(
    private val maxFailures: Int = 5,
    private val lockMillis: Long = 5 * 60 * 1000L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private class State(var failures: Int = 0, var lockedUntil: Long = 0L)

    private val states = HashMap<String, State>()

    /** Milliseconds left on the lock for [address], or 0 when it may try. */
    @Synchronized
    fun lockedFor(address: String): Long {
        val state = states[address] ?: return 0L
        val left = state.lockedUntil - clock()
        return if (left > 0) left else 0L
    }

    /** Records a wrong PIN. Returns true when this one starts a lock. */
    @Synchronized
    fun failed(address: String): Boolean {
        val state = states.getOrPut(address) { State() }
        state.failures++
        if (state.failures < maxFailures) return false
        state.lockedUntil = clock() + lockMillis
        state.failures = 0
        return true
    }

    @Synchronized
    fun succeeded(address: String) {
        states.remove(address)
    }
}
