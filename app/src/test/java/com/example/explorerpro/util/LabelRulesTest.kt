// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabelRulesTest {

    @Test
    fun aGoodEntryGivesItsPathAndNumber() {
        assertEquals("/a/b" to 2, LabelRules.decode("2|/a/b"))
    }

    @Test
    fun aPathWithABarInsideIsKeptWhole() {
        assertEquals("/x|y" to 3, LabelRules.decode(LabelRules.entry("/x|y", 3)))
    }

    @Test
    fun brokenEntriesAreRejected() {
        assertNull(LabelRules.decode("9|/x"))
        assertNull(LabelRules.decode("x|/x"))
        assertNull(LabelRules.decode("|/x"))
        assertNull(LabelRules.decode("3"))
    }

    @Test
    fun givingALabelReplacesTheOldOneForThosePaths() {
        val updated = LabelRules.update(setOf("1|/a", "2|/c"), listOf("/a", "/b"), 4)
        assertEquals(setOf("4|/a", "4|/b", "2|/c"), updated)
    }

    @Test
    fun labelNoneRemovesTheLabel() {
        assertEquals(setOf("2|/c"), LabelRules.update(setOf("1|/a", "2|/c"), listOf("/a"), LabelRules.NONE))
    }

    @Test
    fun theMapHoldsOnlyValidEntries() {
        assertEquals(mapOf("/a" to 1, "/b" to 6), LabelRules.toMap(setOf("1|/a", "6|/b", "bad")))
    }
}
