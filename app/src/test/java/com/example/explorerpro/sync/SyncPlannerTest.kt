// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlannerTest {

    private val t = 1_700_000_000_000L

    private fun file(size: Long, at: Long = t) = SyncEntry(isDir = false, size = size, modified = at)

    private fun folder() = SyncEntry(isDir = true, size = 0L, modified = t)

    private fun plan(
        local: Map<String, SyncEntry> = emptyMap(),
        remote: Map<String, SyncEntry> = emptyMap(),
        last: Map<String, SyncRecord> = emptyMap(),
        propagate: Boolean = false,
        rule: ConflictRule = ConflictRule.NEWER_WINS
    ) = SyncPlanner.plan(local, remote, last, propagate, rule)

    @Test
    fun aNewFileOnEitherSideIsCopiedAcross() {
        assertEquals(listOf(SyncAction.Upload("a.txt")), plan(local = mapOf("a.txt" to file(5))))
        assertEquals(listOf(SyncAction.Download("b.txt")), plan(remote = mapOf("b.txt" to file(3))))
    }

    @Test
    fun aChangeOnOneSideIsCopiedToTheOther() {
        val before = mapOf("a.txt" to SyncRecord(file(5), file(5)))
        val changedHere = plan(
            local = mapOf("a.txt" to file(7, t + 10_000)),
            remote = mapOf("a.txt" to file(5)),
            last = before
        )
        assertEquals(listOf(SyncAction.Upload("a.txt")), changedHere)

        val changedThere = plan(
            local = mapOf("a.txt" to file(5)),
            remote = mapOf("a.txt" to file(9, t + 10_000)),
            last = before
        )
        assertEquals(listOf(SyncAction.Download("a.txt")), changedThere)
    }

    @Test
    fun aChangeOnBothSidesGoesToTheNewerCopy() {
        val before = mapOf("a.txt" to SyncRecord(file(5), file(5)))
        val localNewer = plan(
            local = mapOf("a.txt" to file(6, t + 60_000)),
            remote = mapOf("a.txt" to file(9, t + 30_000)),
            last = before
        )
        assertEquals(listOf(SyncAction.KeepLocal("a.txt")), localNewer)

        val remoteNewer = plan(
            local = mapOf("a.txt" to file(6, t + 10_000)),
            remote = mapOf("a.txt" to file(9, t + 90_000)),
            last = before
        )
        assertEquals(listOf(SyncAction.KeepRemote("a.txt")), remoteNewer)
    }

    @Test
    fun withTheSkipRuleAConflictIsReportedAndNothingIsCopied() {
        val actions = plan(
            local = mapOf("a.txt" to file(6, t + 60_000)),
            remote = mapOf("a.txt" to file(9, t + 30_000)),
            last = mapOf("a.txt" to SyncRecord(file(5), file(5))),
            rule = ConflictRule.SKIP
        )
        assertEquals(listOf(SyncAction.Skip("a.txt", "changed on both sides")), actions)
    }

    @Test
    fun aDeletionOnTheConnectionIsUndoneByDefault() {
        val last = mapOf("a.txt" to SyncRecord(file(5), file(5)))
        val actions = plan(local = mapOf("a.txt" to file(5)), last = last, propagate = false)
        assertEquals(listOf(SyncAction.Upload("a.txt")), actions)
    }

    @Test
    fun aDeletionFollowsWhenThatIsAllowed() {
        val last = mapOf("a.txt" to SyncRecord(file(5), file(5)))
        val actions = plan(local = mapOf("a.txt" to file(5)), last = last, propagate = true)
        assertEquals(listOf(SyncAction.DeleteLocal("a.txt")), actions)
    }

    @Test
    fun aChangeMadeHereIsKeptEvenWhenTheOtherSideDeletedTheFile() {
        val last = mapOf("a.txt" to SyncRecord(file(5), file(5)))
        val actions = plan(local = mapOf("a.txt" to file(8, t + 5_000)), last = last, propagate = true)
        assertEquals(listOf(SyncAction.Upload("a.txt")), actions)
    }

    @Test
    fun aFolderIsNotDeletedWhileAChangeInsideItStillNeedsToCross() {
        val last = mapOf(
            "docs" to SyncRecord(folder(), folder()),
            "docs/a.txt" to SyncRecord(file(5), file(5))
        )
        val actions = plan(
            local = mapOf("docs" to folder(), "docs/a.txt" to file(8, t + 20_000)),
            remote = emptyMap(),
            last = last,
            propagate = true
        )
        assertEquals(listOf(SyncAction.Upload("docs"), SyncAction.Upload("docs/a.txt")), actions)
        assertTrue(actions.none { it is SyncAction.DeleteLocal })
    }

    @Test
    fun identicalFilesProduceNoActions() {
        assertEquals(
            emptyList<SyncAction>(),
            plan(local = mapOf("a" to file(5)), remote = mapOf("a" to file(5)))
        )
    }
}
