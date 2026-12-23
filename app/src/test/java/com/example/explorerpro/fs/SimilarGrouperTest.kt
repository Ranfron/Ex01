// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Random

class SimilarGrouperTest {

    private fun names(groups: List<List<File>>): Set<List<String>> = groups.map { g -> g.map { it.name } }.toSet()

    @Test
    fun oneByOneGivesTheSameGroupsAsAllAtOnce() {
        val rnd = Random(3L)
        repeat(50) {
            // hashes a few bits apart from a handful of bases, so there are real groups and near misses
            val bases = LongArray(6) { rnd.nextLong() }
            val hashes = List(120) { n ->
                var h = bases[rnd.nextInt(bases.size)]
                repeat(rnd.nextInt(7)) { h = h xor (1L shl rnd.nextInt(64)) }
                File("p$n") to h
            }
            val grouper = SimilarImages.Grouper()
            hashes.forEach { grouper.add(it.first, it.second) }
            assertEquals(names(SimilarImages.groups(hashes)), names(grouper.groups()))
        }
    }

    @Test
    fun groupsOnScreenOnlyGrow() {
        val grouper = SimilarImages.Grouper()
        assertEquals(false, grouper.add(File("a"), 0L))
        assertEquals(false, grouper.add(File("b"), -1L))
        assertEquals(true, grouper.add(File("b2"), -1L))
        assertEquals(listOf(listOf("b", "b2")), grouper.groups().map { g -> g.map { it.name } })
        assertEquals(true, grouper.add(File("a2"), 1L)) // one bit from "a"
        assertEquals(listOf(listOf("b", "b2"), listOf("a", "a2")), grouper.groups().map { g -> g.map { it.name } })
    }
}
