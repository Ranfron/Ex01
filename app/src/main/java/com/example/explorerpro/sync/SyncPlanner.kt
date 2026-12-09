// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

import kotlin.math.abs

/**
 * Decides what a two-way sync must do. It is a pure function: it reads the two sides and the state after the
 * last sync, and returns actions. It touches no file, which is why every rule is unit tested.
 *
 * The rules:
 *  - A change on one side is copied to the other side.
 *  - A change on both sides is a conflict, and [ConflictRule] settles it.
 *  - Something deleted on one side is deleted on the other only when [propagateDeletes] is on. Otherwise it is
 *    copied back, so nothing disappears by accident.
 *  - A folder is never deleted while something inside it still has a change that must be kept.
 */
object SyncPlanner {

    /** Times closer than this are the same time. FAT drives and network shares round to whole seconds. */
    const val TIME_TOLERANCE_MS = 2_000L

    fun plan(
        local: Map<String, SyncEntry>,
        remote: Map<String, SyncEntry>,
        last: Map<String, SyncRecord>,
        propagateDeletes: Boolean,
        conflictRule: ConflictRule
    ): List<SyncAction> {
        val actions = ArrayList<SyncAction>()
        for (rel in (local.keys + remote.keys + last.keys).distinct().sorted()) {
            val now = local[rel]
            val other = remote[rel]
            val before = last[rel]
            val action = when {
                now != null && other != null -> bothSides(rel, now, other, before, conflictRule)
                now != null -> onlyLocal(rel, now, before, propagateDeletes)
                other != null -> onlyRemote(rel, other, before, propagateDeletes)
                else -> null
            }
            if (action != null) actions += action
        }
        return order(keepWhatMatters(actions))
    }

    /** True when the item differs from what the last sync left behind. Missing on both sides is not a change. */
    fun changed(now: SyncEntry?, before: SyncEntry?): Boolean = when {
        now == null && before == null -> false
        now == null || before == null -> true
        now.isDir != before.isDir -> true
        now.isDir -> false
        else -> now.size != before.size || abs(now.modified - before.modified) > TIME_TOLERANCE_MS
    }

    private fun same(a: SyncEntry, b: SyncEntry): Boolean = a.isDir == b.isDir &&
        (a.isDir || (a.size == b.size && abs(a.modified - b.modified) <= TIME_TOLERANCE_MS))

    private fun bothSides(
        rel: String,
        now: SyncEntry,
        other: SyncEntry,
        before: SyncRecord?,
        rule: ConflictRule
    ): SyncAction? {
        if (now.isDir != other.isDir) return SyncAction.Skip(rel, "a file and a folder have the same name")
        if (now.isDir || same(now, other)) return null
        val localChanged = changed(now, before?.local)
        val remoteChanged = changed(other, before?.remote)
        return when {
            localChanged && !remoteChanged -> SyncAction.Upload(rel)
            remoteChanged && !localChanged -> SyncAction.Download(rel)
            else -> conflict(rel, localNewer = now.modified >= other.modified, rule = rule)
        }
    }

    private fun onlyLocal(rel: String, now: SyncEntry, before: SyncRecord?, propagate: Boolean): SyncAction {
        val remoteBefore = before?.remote
        return when {
            remoteBefore == null -> SyncAction.Upload(rel)                        // new on this phone
            changed(now, before.local) -> SyncAction.Upload(rel)                 // changed here, so the change is kept
            propagate -> SyncAction.DeleteLocal(rel)                              // deleted on the connection, and allowed to follow
            else -> SyncAction.Upload(rel)                                        // deleted on the connection: put it back
        }
    }

    private fun onlyRemote(rel: String, other: SyncEntry, before: SyncRecord?, propagate: Boolean): SyncAction {
        val localBefore = before?.local
        return when {
            localBefore == null -> SyncAction.Download(rel)                       // new on the connection
            changed(other, before.remote) -> SyncAction.Download(rel)            // changed there, so the change is kept
            propagate -> SyncAction.DeleteRemote(rel)                             // deleted on this phone, and allowed to follow
            else -> SyncAction.Download(rel)                                      // deleted on this phone: bring it back
        }
    }

    private fun conflict(rel: String, localNewer: Boolean, rule: ConflictRule): SyncAction = when (rule) {
        ConflictRule.NEWER_WINS -> if (localNewer) SyncAction.KeepLocal(rel) else SyncAction.KeepRemote(rel)
        ConflictRule.SKIP -> SyncAction.Skip(rel, "changed on both sides")
    }

    /**
     * A folder deleted on one side must not be deleted while something inside it still needs to cross over.
     * Then the folder is restored instead, and the change is carried across after it.
     */
    private fun keepWhatMatters(actions: List<SyncAction>): List<SyncAction> = actions.map { action ->
        when (action) {
            is SyncAction.DeleteLocal -> {
                val localWorkInside = actions.any {
                    it.rel.startsWith(action.rel + "/") && (it is SyncAction.Upload || it is SyncAction.KeepLocal)
                }
                if (localWorkInside) SyncAction.Upload(action.rel) else action
            }
            is SyncAction.DeleteRemote -> {
                val remoteWorkInside = actions.any {
                    it.rel.startsWith(action.rel + "/") && (it is SyncAction.Download || it is SyncAction.KeepRemote)
                }
                if (remoteWorkInside) SyncAction.Download(action.rel) else action
            }
            else -> action
        }
    }

    /** Parents before children when things are created, children before parents when things are deleted. */
    private fun order(actions: List<SyncAction>): List<SyncAction> {
        fun depth(rel: String) = rel.count { it == '/' }
        val creates = actions.filter {
            it is SyncAction.Upload || it is SyncAction.Download || it is SyncAction.KeepLocal || it is SyncAction.KeepRemote
        }.sortedBy { depth(it.rel) }
        val deletes = actions.filter { it is SyncAction.DeleteLocal || it is SyncAction.DeleteRemote }
            .sortedByDescending { depth(it.rel) }
        val skips = actions.filter { it is SyncAction.Skip }
        return creates + deletes + skips
    }
}
