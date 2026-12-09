// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderDiffTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val time = 1_700_000_000_000L

    private fun make(dir: File, name: String, body: String, modified: Long = time): File {
        val file = File(dir, name)
        file.parentFile?.mkdirs()
        file.writeText(body)
        file.setLastModified(modified)
        return file
    }

    @Test
    fun findsWhatIsOnlyOnOneSideAndWhatChanged() {
        val left = tmp.newFolder("left")
        val right = tmp.newFolder("right")
        make(left, "same.txt", "abc")
        make(right, "same.txt", "abc")
        make(left, "bigger.txt", "abc")
        make(right, "bigger.txt", "abcdef")
        make(left, "only-left.txt", "x")
        make(right, "only-right.txt", "y")
        File(right, "sub").mkdir()
        val result = FolderDiff.compare(FolderDiff.scan(left), FolderDiff.scan(right))
        assertEquals(listOf("only-left.txt"), result.onlyLeft)
        assertEquals(listOf("only-right.txt", "sub"), result.onlyRight)
        assertEquals(listOf("bigger.txt"), result.changed)
        assertEquals(1, result.same)
    }

    @Test
    fun smallTimeDifferencesCountAsTheSame() {
        val left = tmp.newFolder("left-times")
        val right = tmp.newFolder("right-times")
        make(left, "a.txt", "abc", time)
        make(right, "a.txt", "abc", time + 1_000)
        make(left, "b.txt", "abc", time)
        make(right, "b.txt", "abc", time + 5_000)
        val result = FolderDiff.compare(FolderDiff.scan(left), FolderDiff.scan(right))
        assertEquals(listOf("b.txt"), result.changed)
        assertEquals(1, result.same)
    }

    @Test
    fun nestedFilesGetTheirRelativePath() {
        val root = tmp.newFolder("nested")
        make(root, "a/b/c.txt", "x")
        assertEquals(listOf("a", "a/b", "a/b/c.txt"), FolderDiff.scan(root).map { it.path })
    }

    @Test
    fun theScanStopsAtTheLimit() {
        val root = tmp.newFolder("many")
        for (i in 1..5) make(root, "f$i.txt", "x")
        assertEquals(2, FolderDiff.scan(root, limit = 2).size)
    }
}
