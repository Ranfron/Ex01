// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class ArchivePasswordsTest {

    @After
    fun cleanUp() = ArchivePasswords.clear()

    @Test
    fun aStoredPasswordComesBack() {
        val f = File("/tmp/archive-passwords-test/a.zip")
        assertNull(ArchivePasswords.get(f))
        ArchivePasswords.put(f, "pw")
        assertEquals("pw", ArchivePasswords.get(f))
    }

    @Test
    fun theSameFileWrittenTwoWaysIsOneKey() {
        ArchivePasswords.put(File("/tmp/x/../x/a.zip"), "pw")
        assertEquals("pw", ArchivePasswords.get(File("/tmp/x/a.zip")))
    }

    @Test
    fun forgetAndClearRemovePasswords() {
        val a = File("/tmp/pw-a.zip")
        val b = File("/tmp/pw-b.zip")
        ArchivePasswords.put(a, "1")
        ArchivePasswords.put(b, "2")
        ArchivePasswords.forget(a)
        assertNull(ArchivePasswords.get(a))
        assertEquals("2", ArchivePasswords.get(b))
        ArchivePasswords.clear()
        assertNull(ArchivePasswords.get(b))
    }

    @Test
    fun wrongForgetsThePasswordAndSaysSo() {
        val f = File("/tmp/pw-c.zip")
        ArchivePasswords.put(f, "bad")
        val e = ArchivePasswords.wrong(f)
        assertTrue(e.wrong)
        assertNull(ArchivePasswords.get(f))
    }

    @Test
    fun theMessageNamesTheFile() {
        assertTrue(ArchivePasswordRequired(File("/tmp/n.7z"), false).message!!.contains("n.7z"))
        assertTrue(ArchivePasswordRequired(File("/tmp/n.7z"), true).message!!.contains("Wrong password"))
    }

    @Test
    fun aFullDiskIsNotAWrongPassword() {
        assertTrue(ArchivePasswords.isDiskProblem(IOException("write failed: ENOSPC (No space left on device)")))
        assertFalse(ArchivePasswords.isDiskProblem(IOException("Checksum verification failed")))
        assertFalse(ArchivePasswords.isDiskProblem(IOException()))
    }
}
