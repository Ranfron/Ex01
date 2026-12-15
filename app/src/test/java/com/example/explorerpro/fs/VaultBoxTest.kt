// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class VaultBoxTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** The same job as the Keystore keys, with a fixed AES key, so the box can be tested without a phone. */
    private class TestKeys : VaultKeys {
        private val key = SecretKeySpec(ByteArray(32) { (it * 7 + 1).toByte() }, "AES")
        override fun password(): CharArray = "test password".toCharArray()
        override fun seal(bytes: ByteArray): ByteArray {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            return iv + c.doFinal(bytes)
        }
        override fun unseal(sealed: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed.copyOfRange(0, 12)))
            return c.doFinal(sealed, 12, sealed.size - 12)
        }
    }

    private fun box(): VaultBox = VaultBox(File(tmp.root, "vault"), TestKeys())

    private fun source(name: String, bytes: ByteArray): File = File(tmp.newFolder(), name).also { it.writeBytes(bytes) }

    @Test
    fun aFileGoesInAndComesBackUnchanged() {
        val secret = "TOP-SECRET-MARKER".toByteArray()
        val data = secret + ByteArray(200_000) { (it % 251).toByte() } // more than three 64 KB pieces
        val src = source("plan.txt", data)
        val box = box()
        val item = box.add(src, FileOps.NoTicker, now = 1000L)
        assertEquals("plan.txt", item.name)
        assertEquals(data.size.toLong(), item.size)

        val stored = File(tmp.root, "vault/" + item.id)
        assertTrue(stored.isFile)
        assertFalse("the content must not be readable", String(stored.readBytes(), Charsets.ISO_8859_1).contains("TOP-SECRET-MARKER"))

        val out = File(tmp.newFolder(), "back.txt")
        box.restore(item, out, FileOps.NoTicker)
        assertArrayEquals(data, out.readBytes())
    }

    @Test
    fun theListShowsNameSizeAndSourceFolderNewestFirst() {
        val box = box()
        val a = source("a.txt", byteArrayOf(1, 2, 3))
        val b = source("b.txt", byteArrayOf(4))
        box.add(a, FileOps.NoTicker, now = 1000L)
        box.add(b, FileOps.NoTicker, now = 2000L)
        val list = box.entries()
        assertEquals(listOf("b.txt", "a.txt"), list.map { it.name })
        assertEquals(listOf(1L, 3L), list.map { it.size })
        assertEquals(a.parent, list[1].from)
    }

    @Test
    fun deletingRemovesBothFiles() {
        val box = box()
        val item = box.add(source("a.txt", byteArrayOf(1)), FileOps.NoTicker)
        box.delete(item)
        assertTrue(box.entries().isEmpty())
        assertTrue(File(tmp.root, "vault").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aDamagedInfoFileIsSkippedNotFatal() {
        val box = box()
        box.add(source("a.txt", byteArrayOf(1)), FileOps.NoTicker, now = 5L)
        File(tmp.root, "vault/9-deadbeef").writeBytes(byteArrayOf(1))
        File(tmp.root, "vault/9-deadbeef.info").writeBytes(byteArrayOf(9, 9, 9))
        assertEquals(listOf("a.txt"), box.entries().map { it.name })
    }

    @Test
    fun leftoversAreRemovedOnlyWhenOldAndOtherFilesAreKept() {
        val box = box()
        box.add(source("a.txt", byteArrayOf(1)), FileOps.NoTicker, now = 5L)
        val dir = File(tmp.root, "vault")
        val oldOrphan = File(dir, "1-aaaaaaaa").also { it.writeBytes(byteArrayOf(1)); it.setLastModified(1000L) }
        val freshOrphan = File(dir, "2-bbbbbbbb.part").also { it.writeBytes(byteArrayOf(1)); it.setLastModified(99_000L) }
        val keyFile = File(dir, "key.bin").also { it.writeBytes(byteArrayOf(7)); it.setLastModified(1000L) }
        box.purgeOrphans(now = 100_000L + 24L * 60 * 60 * 1000 - 50_000L)
        assertFalse(oldOrphan.exists())
        assertTrue(freshOrphan.exists())
        assertTrue(keyFile.exists())
        assertEquals(1, box.entries().size)
    }

    @Test(expected = IOException::class)
    fun aFolderCannotBeAdded() {
        box().add(tmp.newFolder("folder"), FileOps.NoTicker)
    }

    @Test
    fun uniqueNamesGetANumber() {
        val dir = tmp.newFolder("out")
        assertEquals("a.txt", VaultBox.uniqueFile(dir, "a.txt").name)
        File(dir, "a.txt").writeText("x")
        assertEquals("a (1).txt", VaultBox.uniqueFile(dir, "a.txt").name)
        File(dir, "a (1).txt").writeText("x")
        assertEquals("a (2).txt", VaultBox.uniqueFile(dir, "a.txt").name)
        File(dir, "notes").writeText("x")
        assertEquals("notes (1)", VaultBox.uniqueFile(dir, "notes").name)
    }
}
