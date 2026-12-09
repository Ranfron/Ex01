// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.index

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IndexWalkTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun relative(files: List<File>, root: File): Set<String> =
        files.map { it.relativeTo(root).path.replace(File.separatorChar, '/') }.toSet()

    @Test
    fun skipsHiddenNamesAndTheSkippedFoldersContents() {
        val root = tmp.newFolder("root")
        File(root, "a").mkdirs()
        File(root, "a/b.txt").writeText("x")
        File(root, "c.txt").writeText("y")
        File(root, ".hidden").mkdirs()
        File(root, ".hidden/x.txt").writeText("z")
        File(root, "Android/data").mkdirs()
        File(root, "Android/data/q.txt").writeText("q")
        val found = relative(IndexWalk.walk(root, 100) { it == "Android" }, root)
        assertTrue(found.containsAll(listOf("a", "a/b.txt", "c.txt", "Android")))
        assertFalse(found.any { it.startsWith(".hidden") })
        assertFalse(found.any { it.startsWith("Android/") })
    }

    @Test
    fun theLimitIsRespected() {
        val root = tmp.newFolder("many")
        for (i in 1..5) File(root, "f$i.txt").writeText("x")
        assertEquals(2, IndexWalk.walk(root, 2).size)
    }
}
