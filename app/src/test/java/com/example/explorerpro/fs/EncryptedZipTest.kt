// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EncryptedZipTest {

    private val temp = ArrayList<File>()

    @After
    fun cleanUp() {
        ArchivePasswords.clear()
        temp.forEach { it.deleteRecursively() }
    }

    private fun tempDir(): File = Files.createTempDirectory("enczip").toFile().also { temp.add(it) }

    /** A folder with a.txt, and sub/b.txt, packed into an encrypted ZIP. */
    private fun sample(password: String): Pair<File, File> {
        val work = tempDir()
        val src = File(work, "src").apply { mkdir() }
        File(src, "a.txt").writeText("alpha")
        File(src, "sub").mkdir()
        File(src, "sub/b.txt").writeText("bravo bravo bravo")
        val zip = File(work, "secret.zip")
        EncryptedZip.create(listOf(src), zip, password.toCharArray(), FileOps.NoTicker)
        return zip to work
    }

    @Test
    fun aCreatedZipIsEncrypted() {
        val (zip, _) = sample("correct horse")
        assertTrue(EncryptedZip.isEncrypted(zip))
    }

    @Test
    fun aPlainZipIsNotEncrypted() {
        val work = tempDir()
        val f = File(work, "x.txt").apply { writeText("x") }
        val zip = File(work, "plain.zip")
        FileOps.zip(listOf(f), zip, FileOps.NoTicker)
        assertFalse(EncryptedZip.isEncrypted(zip))
    }

    @Test
    fun aFileThatIsNotAZipIsNotEncrypted() {
        val f = File(tempDir(), "no.zip").apply { writeText("this is not a zip") }
        assertFalse(EncryptedZip.isEncrypted(f))
    }

    @Test
    fun theRightPasswordUnpacksEverything() {
        val (zip, work) = sample("correct horse")
        ArchivePasswords.put(zip, "correct horse")
        val dst = File(work, "out")
        Archives.extract(zip, emptyList(), "", dst, FileOps.NoTicker)
        assertEquals("alpha", File(dst, "src/a.txt").readText())
        assertEquals("bravo bravo bravo", File(dst, "src/sub/b.txt").readText())
    }

    @Test
    fun noPasswordAsksForOne() {
        val (zip, work) = sample("correct horse")
        try {
            Archives.extract(zip, emptyList(), "", File(work, "out"), FileOps.NoTicker)
            fail("a password should have been asked for")
        } catch (e: ArchivePasswordRequired) {
            assertFalse(e.wrong)
            assertEquals(zip, e.archive)
        }
    }

    @Test
    fun aWrongPasswordIsReportedAndForgotten() {
        val (zip, work) = sample("correct horse")
        ArchivePasswords.put(zip, "battery staple")
        val dst = File(work, "out")
        try {
            Archives.extract(zip, emptyList(), "", dst, FileOps.NoTicker)
            fail("the wrong password should have been refused")
        } catch (e: ArchivePasswordRequired) {
            assertTrue(e.wrong)
        }
        // forgotten, so the next try asks again instead of repeating the mistake
        assertEquals(null, ArchivePasswords.get(zip))
        // and no half-written file stays behind
        assertFalse(File(dst, "src/a.txt").exists() && File(dst, "src/a.txt").length() == 0L)
    }

    @Test
    fun onePreviewFileCanBeReadWithThePassword() {
        val (zip, _) = sample("correct horse")
        ArchivePasswords.put(zip, "correct horse")
        val out = File(tempDir(), "b.txt")
        EncryptedZip.readTo(zip, "src/sub/b.txt", out)
        assertEquals("bravo bravo bravo", out.readText())
    }

    @Test
    fun theNamesCanBeListedWithoutAPassword() {
        val (zip, _) = sample("correct horse")
        val names = Archives.list(zip, "src").map { it.name }
        assertTrue(names.containsAll(listOf("sub", "a.txt")))
    }

    @Test
    fun onlyTheChosenFolderIsUnpacked() {
        val (zip, work) = sample("correct horse")
        ArchivePasswords.put(zip, "correct horse")
        val dst = File(work, "only")
        Archives.extract(zip, listOf("src/sub"), "src", dst, FileOps.NoTicker)
        assertEquals("bravo bravo bravo", File(dst, "sub/b.txt").readText())
        assertFalse(File(dst, "a.txt").exists())
    }
}
