// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ApkToolsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun theSignedCopyGetsAFreeName() {
        assertEquals("app-signed.apk", ApkTools.outputName("app.apk", emptyList()))
        assertEquals("app-signed (1).apk", ApkTools.outputName("app.apk", listOf("app-signed.apk")))
        assertEquals("noext-signed", ApkTools.outputName("noext", emptyList()))
    }

    @Test
    fun aKeyIsCreatedOnceAndLoadsBack() {
        val file = File(tmp.root, "key.p12")
        val password = "secret-pass".toCharArray()
        val made = ApkSigningKey.create(file, password)
        val loaded = ApkSigningKey.load(file, password)!!
        assertEquals(made.fingerprint, loaded.fingerprint)
        assertTrue(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(made.fingerprint))
    }

    @Test
    fun noKeyFileMeansNoKey() {
        assertEquals(null, ApkSigningKey.load(File(tmp.root, "missing.p12"), "x".toCharArray()))
    }

    @Test
    fun aFileThatIsNotAnApkIsRefused() {
        val key = ApkSigningKey.create(File(tmp.root, "k.p12"), "pw".toCharArray())
        val fake = File(tmp.root, "fake.apk").apply { writeText("not a zip") }
        assertThrows(ApkTools.Failure::class.java) { ApkTools.sign(fake, File(tmp.root, "out.apk"), key) }
        assertThrows(ApkTools.Failure::class.java) { ApkTools.verify(fake) }
    }
}
