// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class FtpListingTest {

    private val now = LocalDateTime.of(2026, 12, 5, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun unixFileKeepsSpacesInTheName() {
        val item = FtpListing.parseList("-rw-r--r--   1 ftp      ftp          1234 Jan  5 12:30 my file name.txt", now)!!
        assertEquals("my file name.txt", item.name)
        assertFalse(item.isDir)
        assertEquals(1234L, item.size)
        assertTrue(item.modified > 0)
    }

    @Test
    fun unixFolderWithAYear() {
        val item = FtpListing.parseList("drwxr-xr-x   2 root  wheel      4096 Mar 14  2023 Photos", now)!!
        assertTrue(item.isDir)
        assertEquals("Photos", item.name)
        assertEquals(0L, item.size)
        assertEquals(LocalDate.of(2023, 3, 14).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), item.modified)
    }

    @Test
    fun aLinkShowsOnlyItsName() {
        assertEquals("link", FtpListing.parseList("lrwxrwxrwx 1 u g 11 Jan  1 00:00 link -> /target/path", now)!!.name)
    }

    @Test
    fun unixLineWithoutAGroupColumn() {
        val item = FtpListing.parseList("-rw-r--r-- 1 owner 999 Feb 28 08:15 nogroup.bin", now)!!
        assertEquals("nogroup.bin", item.name)
        assertEquals(999L, item.size)
    }

    @Test
    fun aTimeInTheFutureMeansLastYear() {
        assertTrue(FtpListing.parseList("-rw-r--r-- 1 u g 1 Dec 30 10:00 f", now)!!.modified < now)
    }

    @Test
    fun windowsStyleLines() {
        val dir = FtpListing.parseList("01-02-24  03:04PM       <DIR>          Docs and more", now)!!
        assertTrue(dir.isDir)
        assertEquals("Docs and more", dir.name)
        val file = FtpListing.parseList("12-31-2023 11:59PM 5678 data.csv", now)!!
        assertFalse(file.isDir)
        assertEquals(5678L, file.size)
    }

    @Test
    fun linesThatAreNotFilesAreSkipped() {
        assertNull(FtpListing.parseList("total 48", now))
        assertNull(FtpListing.parseList("", now))
        assertNull(FtpListing.parseList("srw-rw-rw- 1 u g 0 Jan 1 00:00 socket", now))
    }

    @Test
    fun mlsdGivesExactSizeAndTime() {
        val item = FtpListing.parseMlsd("type=file;size=12;modify=20240102030405; my file.txt")!!
        assertEquals("my file.txt", item.name)
        assertEquals(12L, item.size)
        assertFalse(item.isDir)
        assertEquals(1704164645000L, item.modified)
    }

    @Test
    fun mlsdSkipsTheFolderItselfAndItsParent() {
        assertTrue(FtpListing.parseMlsd("type=dir;modify=20240102030405; sub")!!.isDir)
        assertNull(FtpListing.parseMlsd("type=cdir; ."))
        assertNull(FtpListing.parseMlsd("type=pdir; .."))
        assertNull(FtpListing.parseMlsd("nonsense"))
        assertNotNull(FtpListing.parseMlsd("type=file;size=0; empty"))
    }
}
