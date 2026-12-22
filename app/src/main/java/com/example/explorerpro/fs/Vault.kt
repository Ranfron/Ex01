// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected files (".epro"). AES-256-GCM, the key comes from the password with PBKDF2-HMAC-SHA256.
 * The data is cut into 64 KB pieces and every piece is encrypted and checked on its own, so even a
 * multi-gigabyte file needs only a little memory, a changed byte is noticed, and so is a file that was
 * cut short (the last piece is marked as the last one).
 *
 * File layout: "EPR1" | salt (16) | nonce prefix (4) | piece size (4) | PBKDF2 rounds (4) | pieces...
 * A piece is its ciphertext plus the 16-byte GCM tag. Nonce = prefix + piece number (8 bytes).
 * The header and the "last piece" flag are part of what every piece authenticates.
 */
object Vault {

    const val EXT = "epro"

    /** The password is wrong (or this is not one of our files): the first piece did not open. */
    class WrongPasswordException : IOException("Wrong password")

    /** A later piece did not open, or the file ends too early: it was damaged or changed. */
    class DamagedException : IOException("The file is damaged")

    private val MAGIC = byteArrayOf('E'.code.toByte(), 'P'.code.toByte(), 'R'.code.toByte(), '1'.code.toByte())
    private const val SALT_LEN = 16
    private const val PREFIX_LEN = 4
    private const val HEADER_LEN = 4 + SALT_LEN + PREFIX_LEN + 4 + 4
    private const val PIECE = 64 * 1024
    private const val TAG_BYTES = 16
    /**
     * PBKDF2 rounds for a password a person types (600,000 is the current OWASP advice for PBKDF2-HMAC-SHA256; it was 150,000
     * before 3.17). The count is written in the file header, so older files still open with the count they were made with.
     */
    const val ROUNDS = 600_000

    /** Rounds for a key that is already 256 random bits (the vault's key in the Keystore): slowing it down would add no safety. */
    const val KEY_ROUNDS = 150_000
    private const val MAX_ROUNDS = 5_000_000 // a header asking for more is not from us (and would freeze the phone)

    fun isEncrypted(name: String): Boolean = name.lowercase().endsWith(".$EXT") && name.length > EXT.length + 1

    /** "notes.txt.epro" -> "notes.txt" */
    fun plainName(name: String): String =
        if (isEncrypted(name)) name.substring(0, name.length - EXT.length - 1) else "$name.decrypted"

    private fun deriveKey(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun nonce(prefix: ByteArray, counter: Long): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, PREFIX_LEN)
        for (i in 0 until 8) n[4 + i] = (counter shr (56 - 8 * i)).toByte()
        return n
    }

    private fun aad(header: ByteArray, last: Boolean): ByteArray = header + byteArrayOf(if (last) 1 else 0)

    /** Reads up to [len] bytes; fewer only at the end of the stream. */
    private fun readUpTo(input: InputStream, buf: ByteArray, len: Int): Int {
        var got = 0
        while (got < len) {
            val n = input.read(buf, got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    /** Writes the encrypted copy of [src] to [dst]. A failed or cancelled run leaves no [dst] behind. */
    fun encrypt(src: File, dst: File, password: CharArray, t: FileOps.Ticker, rounds: Int = ROUNDS) {
        require(rounds in 1..MAX_ROUNDS) { "rounds out of range" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val prefix = ByteArray(PREFIX_LEN).also { random.nextBytes(it) }
        val header = ByteArray(HEADER_LEN)
        System.arraycopy(MAGIC, 0, header, 0, 4)
        System.arraycopy(salt, 0, header, 4, SALT_LEN)
        System.arraycopy(prefix, 0, header, 4 + SALT_LEN, PREFIX_LEN)
        putInt(header, 4 + SALT_LEN + PREFIX_LEN, PIECE)
        putInt(header, 4 + SALT_LEN + PREFIX_LEN + 4, rounds)

        val key = deriveKey(password, salt, rounds)
        val tmp = File(dst.parentFile, dst.name + ".part")
        try {
            BufferedInputStream(FileInputStream(src), PIECE).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), PIECE).use { output ->
                    output.write(header)
                    var cur = ByteArray(PIECE)
                    var next = ByteArray(PIECE)
                    var curLen = readUpTo(input, cur, PIECE)
                    var counter = 0L
                    while (true) {
                        val nextLen = if (curLen == PIECE) readUpTo(input, next, PIECE) else 0
                        val last = nextLen == 0
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, nonce(prefix, counter)))
                        cipher.updateAAD(aad(header, last))
                        output.write(cipher.doFinal(cur, 0, curLen))
                        t.tick(curLen.toLong())
                        if (last) break
                        val swap = cur
                        cur = next
                        next = swap
                        curLen = nextLen
                        counter++
                    }
                }
            }
            if (!tmp.renameTo(dst)) throw IOException("Cannot create ${dst.name}")
            dst.setLastModified(src.lastModified())
        } catch (e: Throwable) {
            tmp.delete() // dst is only created by the final rename, so there is nothing else to clean up
            throw e
        }
    }

    /**
     * Writes the decrypted copy of [src] to [dst]. Throws [WrongPasswordException] when the first piece does
     * not open and [DamagedException] when a later one does not. Nothing is left behind on failure.
     */
    fun decrypt(src: File, dst: File, password: CharArray, t: FileOps.Ticker) {
        val tmp = File(dst.parentFile, dst.name + ".part")
        try {
            BufferedInputStream(FileInputStream(src), PIECE + TAG_BYTES).use { input ->
                val header = ByteArray(HEADER_LEN)
                if (readUpTo(input, header, HEADER_LEN) < HEADER_LEN || !header.copyOfRange(0, 4).contentEquals(MAGIC)) {
                    throw WrongPasswordException() // not one of our files
                }
                val salt = header.copyOfRange(4, 4 + SALT_LEN)
                val prefix = header.copyOfRange(4 + SALT_LEN, 4 + SALT_LEN + PREFIX_LEN)
                val piece = getInt(header, 4 + SALT_LEN + PREFIX_LEN)
                val rounds = getInt(header, 4 + SALT_LEN + PREFIX_LEN + 4)
                if (piece < 1024 || piece > 16 * 1024 * 1024 || rounds < 1 || rounds > MAX_ROUNDS) throw WrongPasswordException()

                val key = deriveKey(password, salt, rounds)
                val size = piece + TAG_BYTES
                BufferedOutputStream(FileOutputStream(tmp), PIECE).use { output ->
                    var cur = ByteArray(size)
                    var next = ByteArray(size)
                    var curLen = readUpTo(input, cur, size)
                    if (curLen < TAG_BYTES) throw DamagedException()
                    var counter = 0L
                    while (true) {
                        val nextLen = if (curLen == size) readUpTo(input, next, size) else 0
                        val last = nextLen == 0
                        val plain = try {
                            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, nonce(prefix, counter)))
                            cipher.updateAAD(aad(header, last))
                            cipher.doFinal(cur, 0, curLen)
                        } catch (_: GeneralSecurityException) {
                            if (counter == 0L) throw WrongPasswordException() else throw DamagedException()
                        }
                        output.write(plain)
                        t.tick(curLen.toLong())
                        if (last) break
                        if (nextLen < TAG_BYTES) throw DamagedException()
                        val swap = cur
                        cur = next
                        next = swap
                        curLen = nextLen
                        counter++
                    }
                }
            }
            if (!tmp.renameTo(dst)) throw IOException("Cannot create ${dst.name}")
            dst.setLastModified(src.lastModified())
        } catch (e: Throwable) {
            tmp.delete() // dst is only created by the final rename, so there is nothing else to clean up
            throw e
        }
    }

    private fun putInt(b: ByteArray, off: Int, v: Int) {
        for (i in 0 until 4) b[off + i] = (v shr (24 - 8 * i)).toByte()
    }

    private fun getInt(b: ByteArray, off: Int): Int {
        var v = 0
        for (i in 0 until 4) v = (v shl 8) or (b[off + i].toInt() and 0xff)
        return v
    }
}
