// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingMemoryTest {

    @Test
    fun placesSurviveBeingSavedAndRead() {
        val map = LinkedHashMap<String, String>()
        ReadingMemory.put(map, "/sdcard/a.pdf", ReadingMemory.encode(12f, 2.5f, 0.25f))
        ReadingMemory.put(map, "/sdcard/b.txt", ReadingMemory.encode(300f))
        val back = ReadingMemory.parse(ReadingMemory.serialize(map))
        assertEquals(map, back)
        assertEquals(listOf(12f, 2.5f, 0.25f), ReadingMemory.numbers(back["/sdcard/a.pdf"]))
    }

    @Test
    fun theNumbersAreWrittenShortly() {
        assertEquals("12;2.5;0.25", ReadingMemory.encode(12f, 2.5f, 0.25f))
        assertEquals("0", ReadingMemory.encode(0f))
        assertEquals("1", ReadingMemory.encode(1f))
    }

    @Test
    fun anUnreadableNumberIsZero() {
        assertEquals(listOf(3f, 0f), ReadingMemory.numbers("3;x"))
        assertEquals(emptyList<Float>(), ReadingMemory.numbers(null))
        assertEquals(emptyList<Float>(), ReadingMemory.numbers(""))
    }

    @Test
    fun theNewestPlaceIsKeptAndTheOldestForgotten() {
        val map = LinkedHashMap<String, String>()
        for (i in 1..5) ReadingMemory.put(map, "f$i", "$i", max = 3)
        assertEquals(listOf("f3", "f4", "f5"), map.keys.toList())
        ReadingMemory.put(map, "f3", "9", max = 3) // opened again: it becomes the newest
        assertEquals(listOf("f4", "f5", "f3"), map.keys.toList())
        assertEquals("9", map["f3"])
    }

    @Test
    fun badEntriesAreIgnored() {
        val map = LinkedHashMap<String, String>()
        ReadingMemory.put(map, "", "1")
        ReadingMemory.put(map, "a\tb", "1")
        ReadingMemory.put(map, "a", "1\n2")
        ReadingMemory.put(map, "ok", "")
        assertTrue(map.isEmpty())
        assertEquals(mapOf("good" to "5"), ReadingMemory.parse("junk\n\tno\nnovalue\t\ngood\t5"))
    }
}
