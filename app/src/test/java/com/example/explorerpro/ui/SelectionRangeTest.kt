// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionRangeTest {

    private val order = listOf("a", "b", "c", "d", "e")

    @Test
    fun theFirstLongPressPicksOneRow() {
        assertEquals(setOf("c"), SelectionRange.extend(order, emptySet(), null, "c"))
    }

    @Test
    fun theNextOnePicksTheRangeInEitherDirection() {
        assertEquals(setOf("b", "c", "d"), SelectionRange.extend(order, setOf("b"), "b", "d"))
        assertEquals(setOf("d", "b", "c"), SelectionRange.extend(order, setOf("d"), "d", "b"))
    }

    @Test
    fun anUnpickedOrVanishedAnchorAddsOnlyTheRow() {
        assertEquals(setOf("a", "e"), SelectionRange.extend(order, setOf("a"), "c", "e"))
        assertEquals(setOf("z", "e"), SelectionRange.extend(order, setOf("z"), "z", "e"))
    }
}
