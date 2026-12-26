// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppDataTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun onlyRealPackageNamesAreAccepted() {
        assertTrue(AppData.validPackage("com.example.app"))
        assertTrue(AppData.validPackage("org.a_b.c1"))
        assertFalse(AppData.validPackage("../etc"))
        assertFalse(AppData.validPackage("com"))
        assertFalse(AppData.validPackage("a b.c"))
        assertFalse(AppData.validPackage("com.x;rm -rf /"))
    }

    @Test
    fun cacheGroupFollowsInstalld() {
        assertEquals(20123, AppData.cacheGid(10123))
        assertEquals(120123, AppData.cacheGid(110123))
    }

    @Test
    fun uidComesFromThePackageLineOnly() {
        assertEquals(10123, AppData.uidFrom("package:com.x.y uid:10123\n", "com.x.y"))
        assertEquals(10124, AppData.uidFrom("package:com.x.yz uid:10000\npackage:com.x.y uid:10124\n", "com.x.y"))
        assertNull(AppData.uidFrom("", "com.x.y"))
    }

    @Test
    fun restoreMarkersGiveReasons() {
        assertEquals("This backup does not match this app", AppData.explainRestore("BAD_TAR"))
        assertEquals("App is not installed", AppData.explainRestore("NOT_INSTALLED"))
        assertNull(AppData.explainRestore("something else"))
    }

    @Test
    fun backupsOfOneAppAreListedNewestFirst() {
        val dir = tmp.root
        for (name in listOf(
            "com.x-data-20260101-000000.tar.gz",
            "com.x-data-20260202-000000.tar.gz",
            "com.xy-data-20260303-000000.tar.gz",
            "com.x-data-20260303-000001-before-restore.tar.gz",
            "com.x-notes.txt",
        )) File(dir, name).writeText("")
        val names = AppData.archivesOf(dir, "com.x").map { it.name }
        assertEquals(
            listOf(
                "com.x-data-20260303-000001-before-restore.tar.gz",
                "com.x-data-20260202-000000.tar.gz",
                "com.x-data-20260101-000000.tar.gz",
            ),
            names
        )
    }

    @Test
    fun archiveNamesCarryThePackageAndTime() {
        val name = AppData.archiveName("com.x.y", 0L)
        assertTrue(name.startsWith("com.x.y-data-"))
        assertTrue(name.endsWith(".tar.gz"))
        assertTrue(AppData.archiveName("com.x.y", 0L, safety = true).contains("-before-restore"))
    }

    @Test
    fun scriptsRefuseBadInput() {
        assertThrows(IllegalArgumentException::class.java) { AppData.restoreScript("../x", 10123) }
        assertThrows(IllegalArgumentException::class.java) { AppData.restoreScript("com.x.y", 0) }
        assertThrows(IllegalArgumentException::class.java) { AppData.backupScript("bad") }
    }

    @Test
    fun theRestoreScriptReadsTheArchiveFromInputAndFixesOwnership() {
        val script = AppData.restoreScript("com.x.y", 10123)
        assertTrue(script.contains("tar -C /data/local/tmp/ep-restore-com.x.y -xf -"))
        assertTrue(script.contains("chown -R 10123:10123"))
        assertTrue(script.contains("chown -R 10123:20123"))
        assertTrue(script.contains("NOT_INSTALLED"))
        assertTrue(script.contains("BAD_TAR"))
    }

    @Test
    fun theBackupScriptWritesOnlyTheTarToStandardOutput() {
        val script = AppData.backupScript("com.x.y")
        assertTrue(script.contains("tar -C /data/data -cf - com.x.y"))
        assertTrue(script.contains("NO_DATA"))
    }
}
