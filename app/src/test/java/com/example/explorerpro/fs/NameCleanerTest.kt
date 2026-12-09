// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NameCleanerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun spacesBecomeUnderscoresAndTheExtensionIsLowercase() {
        assertEquals("My_File_(1).txt", NameCleaner.clean("My  File (1).TXT"))
    }

    @Test
    fun unsafeCharactersBecomeDashesAndTheEndsAreTrimmed() {
        assertEquals("a-b-c.pdf", NameCleaner.clean("a:b*c?.pdf"))
    }

    @Test
    fun lettersOfEveryLanguageAreKept() {
        val cleaned = NameCleaner.clean("मेरी फ़ाइल.PDF")
        assertTrue(cleaned.startsWith("मेरी"))
        assertTrue(cleaned.endsWith(".pdf"))
        assertTrue(cleaned.contains("_"))
    }

    @Test
    fun aNameThatCleansToNothingIsKept() {
        assertEquals("***", NameCleaner.clean("***"))
    }

    @Test
    fun folderNamesKeepTheirDots() {
        assertEquals("My_Folder.v2", NameCleaner.clean("My Folder.v2", isDir = true))
    }

    @Test
    fun aCleanNameDoesNotChange() {
        assertEquals("clean_name.txt", NameCleaner.clean("clean_name.txt"))
    }

    @Test
    fun repeatedDashesAndUnderscoresCollapse() {
        assertEquals("a-b_c.txt", NameCleaner.clean("a--b__c.txt"))
    }

    @Test
    fun clashesGetANumberAndCleanFilesAreLeftAlone() {
        val folder = tmp.newFolder("names")
        val messy = File(folder, "a b.txt").apply { writeText("x") }
        File(folder, "a_b.txt").writeText("y")
        val fine = File(folder, "fine.txt").apply { writeText("z") }
        assertEquals(listOf(messy to "a_b (1).txt"), NameCleaner.plan(listOf(messy, fine)))
    }
}
