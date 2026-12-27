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

/** The Argon2id format (EPR2) that new vault files use, next to the PBKDF2 files made before. */
class VaultArgon2Test {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker
    private val piece = 64 * 1024
    private val password = "argon phrase ü名".toCharArray()

    private fun plain(name: String, size: Int) =
        File(folder.root, name).also { f -> f.writeBytes(ByteArray(size) { (it * 37 + size).toByte() }) }

    @Test
    fun aMultiPieceFileRoundTripsWithArgon2() {
        val src = plain("a.bin", 2 * piece + 5)
        val enc = File(folder.root, "a.bin.epro")
        Vault.encrypt(src, enc, password.copyOf(), quiet)
        assertEquals("EPR2", String(enc.readBytes().copyOf(4), Charsets.ISO_8859_1))
        val back = File(folder.root, "back.bin")
        Vault.decrypt(enc, back, password.copyOf(), quiet)
        assertArrayEquals(src.readBytes(), back.readBytes())
    }

    @Test
    fun theOldPbkdf2FormatStillDecrypts() {
        val src = plain("old.bin", 100)
        val enc = File(folder.root, "old.bin.epro")
        Vault.encrypt(src, enc, password.copyOf(), quiet, kdf = Vault.Kdf.PBKDF2)
        assertEquals("EPR1", String(enc.readBytes().copyOf(4), Charsets.ISO_8859_1))
        val back = File(folder.root, "old-back.bin")
        Vault.decrypt(enc, back, password.copyOf(), quiet)
        assertArrayEquals(src.readBytes(), back.readBytes())
    }

    @Test
    fun aWrongPasswordIsRefusedForArgon2() {
        val enc = File(folder.root, "w.epro")
        Vault.encrypt(plain("w.bin", 10), enc, password.copyOf(), quiet)
        val out = File(folder.root, "w-out")
        val refused = runCatching { Vault.decrypt(enc, out, "wrong".toCharArray(), quiet) }.exceptionOrNull()
        assertTrue(refused is Vault.WrongPasswordException)
        assertFalse(out.exists())
    }

    @Test
    fun aChangedArgon2FileIsDetected() {
        val enc = File(folder.root, "c.epro")
        Vault.encrypt(plain("c.bin", 2 * piece), enc, password.copyOf(), quiet)
        java.io.RandomAccessFile(enc, "rw").use { f ->
            // a byte in the second piece: a change in the first piece reads as a wrong password (see Vault.decrypt)
            val at = 40L + (64 * 1024 + 16) + 100
            f.seek(at)
            val b = f.read()
            f.seek(at)
            f.write(b xor 1)
        }
        val out = File(folder.root, "c-out")
        val failed = runCatching { Vault.decrypt(enc, out, password.copyOf(), quiet) }.exceptionOrNull()
        assertTrue(failed is Vault.DamagedException)
        assertFalse(out.exists())
    }

    @Test
    fun aHeaderAskingForHugeMemoryIsNotTrusted() {
        val enc = File(folder.root, "h.epro")
        Vault.encrypt(plain("h.bin", 10), enc, password.copyOf(), quiet)
        java.io.RandomAccessFile(enc, "rw").use { f ->
            f.seek(4L + 16 + 4 + 4) // the memory field
            f.write(byteArrayOf(0x7f, 0, 0, 0))
        }
        val failed = runCatching { Vault.decrypt(enc, File(folder.root, "h-out"), password.copyOf(), quiet) }.exceptionOrNull()
        assertTrue(failed is Vault.WrongPasswordException)
    }
}
