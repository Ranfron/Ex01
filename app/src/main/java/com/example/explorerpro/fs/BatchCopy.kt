// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** What happened to one item of a batch: copied and checked, copied without a size check, or failed. */
sealed interface ItemResult<out T> {
    val item: T

    data class Verified<T>(override val item: T) : ItemResult<T>

    data class Unverified<T>(override val item: T) : ItemResult<T>

    data class Failed<T>(override val item: T, val reason: String) : ItemResult<T>
}

/** Runs a batch where one item's failure must not stop the others. Pure logic, unit tested. */
object BatchCopy {

    /**
     * The outcome of a batch. [notStarted] holds the items that were never tried because the batch was cancelled;
     * [cancelled] is true only when there were such items.
     */
    class Report<T>(
        val results: List<ItemResult<T>>,
        val notStarted: List<T>,
        val cancelled: Boolean
    ) {
        val verified: List<T>
            get() = results.mapNotNull { r -> if (r is ItemResult.Verified) r.item else null }

        val unverified: List<T>
            get() = results.mapNotNull { r -> if (r is ItemResult.Unverified) r.item else null }

        val failed: List<ItemResult.Failed<T>>
            get() = results.mapNotNull { r -> if (r is ItemResult.Failed) r else null }
    }

    /**
     * Runs [copy] for every item in order. An exception from [copy] becomes a failed result for that item, and the
     * batch goes on. [isCancelled] is checked before each item and after each one.
     */
    fun <T> run(items: List<T>, isCancelled: () -> Boolean, copy: (T) -> ItemResult<T>): Report<T> {
        val results = ArrayList<ItemResult<T>>()
        for ((index, item) in items.withIndex()) {
            if (isCancelled()) {
                return Report(results, items.subList(index, items.size).toList(), true)
            }
            val result = try {
                copy(item)
            } catch (e: Exception) {
                ItemResult.Failed(item, e.message ?: e.javaClass.simpleName)
            }
            results.add(result)
            if (isCancelled() && index + 1 < items.size) {
                val rest = items.subList(index + 1, items.size).toList()
                return Report(results, rest, true)
            }
        }
        return Report(results, emptyList(), false)
    }
}

/** Decides what a copy's size check means. Pure logic, unit tested. */
object SizeCheck {

    enum class Verdict { VERIFIED, UNVERIFIED, MISMATCH }

    /**
     * [reported] is the size the provider gives for the new document. Null or negative means the provider does not
     * know the size: that is not a failure, so the copy is kept but marked as not checked.
     */
    fun verdict(expected: Long, reported: Long?): Verdict = when {
        reported == null || reported < 0L -> Verdict.UNVERIFIED
        reported == expected -> Verdict.VERIFIED
        else -> Verdict.MISMATCH
    }
}
