// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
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
 * Encrypted files of the vault. The file is cut into 64 KB pieces, each sealed with AES-256-GCM; a piece's header and
 * its "last piece" flag are authenticated, so a changed, cut or extended file is detected.
 *
 * Two formats: EPR1 (PBKDF2-SHA256, files made before 3.33) and EPR2 (Argon2id, memory-hard, used for new files, the
 * same approach as Wize's vault). Both decrypt; only EPR2 is written by default.
 */
object Vault {
    const val EXT = "epro"

    class WrongPasswordException : IOException("Wrong password")
    class DamagedException : IOException("The file is damaged")

    /** How the key is made from the password. */
    enum class Kdf { PBKDF2, ARGON2ID }

    private val MAGIC1 = byteArrayOf('E'.code.toByte(), 'P'.code.toByte(), 'R'.code.toByte(), '1'.code.toByte())
    private val MAGIC2 = byteArrayOf('E'.code.toByte(), 'P'.code.toByte(), 'R'.code.toByte(), '2'.code.toByte())
    private const val SALT_LEN = 16
    private const val PREFIX_LEN = 4
    private const val HEADER_LEN_1 = 4 + SALT_LEN + PREFIX_LEN + 4 + 4
    private const val HEADER_LEN_2 = 4 + SALT_LEN + PREFIX_LEN + 4 + 4 + 4 + 4
    private const val PIECE = 64 * 1024
    private const val TAG_BYTES = 16
    private const val KEY_BYTES = 32

    const val ROUNDS = 600_000
    const val KEY_ROUNDS = 150_000
    private const val MAX_ROUNDS = 5_000_000 // a header asking for more is not from us (and would freeze the phone)

    /** Argon2id settings for new files: 32 MB, 3 passes, one lane (about a second on a phone). */
    const val ARGON_MEMORY_KIB = 32 * 1024
    const val ARGON_ITERATIONS = 3
    const val ARGON_PARALLELISM = 1
    private const val MIN_MEMORY_KIB = 8 * 1024
    private const val MAX_MEMORY_KIB = 64 * 1024 // more than this could fail on a low-memory phone
    private const val MAX_ITERATIONS = 10
    private const val MAX_PARALLELISM = 4

    fun isEncrypted(name: String): Boolean = name.lowercase().endsWith(".$EXT") && name.length > EXT.length + 1

    fun plainName(name: String): String =
        if (isEncrypted(name)) name.substring(0, name.length - EXT.length - 1) else "$name.decrypted"

    private fun deriveKeyPbkdf2(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun deriveKeyArgon2(password: CharArray, salt: ByteArray, memoryKib: Int, iterations: Int, parallelism: Int): SecretKeySpec {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(salt)
            .withMemoryAsKB(memoryKib)
            .withIterations(iterations)
            .withParallelism(parallelism)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        val out = ByteArray(KEY_BYTES)
        generator.generateBytes(password, out)
        return SecretKeySpec(out, "AES")
    }

    private fun nonce(prefix: ByteArray, counter: Long): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, PREFIX_LEN)
        for (i in 0 until 8) n[4 + i] = (counter shr (56 - 8 * i)).toByte()
        return n
    }

    private fun aad(header: ByteArray, last: Boolean): ByteArray = header + byteArrayOf(if (last) 1 else 0)

    private fun readUpTo(input: InputStream, buf: ByteArray, len: Int): Int {
        var got = 0
        while (got < len) {
            val n = input.read(buf, got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    fun encrypt(
        src: File,
        dst: File,
        password: CharArray,
        t: FileOps.Ticker,
        rounds: Int = ROUNDS,
        kdf: Kdf = Kdf.ARGON2ID,
    ) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val prefix = ByteArray(PREFIX_LEN).also { random.nextBytes(it) }
        val header: ByteArray
        val key: SecretKeySpec
        when (kdf) {
            Kdf.PBKDF2 -> {
                require(rounds in 1..MAX_ROUNDS) { "rounds out of range" }
                header = ByteArray(HEADER_LEN_1)
                System.arraycopy(MAGIC1, 0, header, 0, 4)
                System.arraycopy(salt, 0, header, 4, SALT_LEN)
                System.arraycopy(prefix, 0, header, 4 + SALT_LEN, PREFIX_LEN)
                putInt(header, 4 + SALT_LEN + PREFIX_LEN, PIECE)
                putInt(header, 4 + SALT_LEN + PREFIX_LEN + 4, rounds)
                key = deriveKeyPbkdf2(password, salt, rounds)
            }
            Kdf.ARGON2ID -> {
                header = ByteArray(HEADER_LEN_2)
                System.arraycopy(MAGIC2, 0, header, 0, 4)
                System.arraycopy(salt, 0, header, 4, SALT_LEN)
                System.arraycopy(prefix, 0, header, 4 + SALT_LEN, PREFIX_LEN)
                var at = 4 + SALT_LEN + PREFIX_LEN
                putInt(header, at, PIECE); at += 4
                putInt(header, at, ARGON_MEMORY_KIB); at += 4
                putInt(header, at, ARGON_ITERATIONS); at += 4
                putInt(header, at, ARGON_PARALLELISM)
                key = deriveKeyArgon2(password, salt, ARGON_MEMORY_KIB, ARGON_ITERATIONS, ARGON_PARALLELISM)
            }
        }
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

    fun decrypt(src: File, dst: File, password: CharArray, t: FileOps.Ticker) {
        val tmp = File(dst.parentFile, dst.name + ".part")
        try {
            BufferedInputStream(FileInputStream(src), PIECE + TAG_BYTES).use { input ->
                val magic = ByteArray(4)
                if (readUpTo(input, magic, 4) < 4) throw WrongPasswordException() // not one of our files
                val header: ByteArray
                val key: SecretKeySpec
                when {
                    magic.contentEquals(MAGIC1) -> {
                        header = ByteArray(HEADER_LEN_1)
                        System.arraycopy(magic, 0, header, 0, 4)
                        if (readUpTo(input, header, HEADER_LEN_1, 4) < HEADER_LEN_1 - 4) throw WrongPasswordException()
                        val salt = header.copyOfRange(4, 4 + SALT_LEN)
                        val piece = getInt(header, 4 + SALT_LEN + PREFIX_LEN)
                        val rounds = getInt(header, 4 + SALT_LEN + PREFIX_LEN + 4)
                        if (piece < 1024 || piece > 16 * 1024 * 1024 || rounds < 1 || rounds > MAX_ROUNDS) throw WrongPasswordException()
                        key = deriveKeyPbkdf2(password, salt, rounds)
                    }
                    magic.contentEquals(MAGIC2) -> {
                        header = ByteArray(HEADER_LEN_2)
                        System.arraycopy(magic, 0, header, 0, 4)
                        if (readUpTo(input, header, HEADER_LEN_2, 4) < HEADER_LEN_2 - 4) throw WrongPasswordException()
                        val salt = header.copyOfRange(4, 4 + SALT_LEN)
                        var at = 4 + SALT_LEN + PREFIX_LEN
                        val piece = getInt(header, at); at += 4
                        val memoryKib = getInt(header, at); at += 4
                        val iterations = getInt(header, at); at += 4
                        val parallelism = getInt(header, at)
                        if (piece < 1024 || piece > 16 * 1024 * 1024 ||
                            memoryKib !in MIN_MEMORY_KIB..MAX_MEMORY_KIB ||
                            iterations !in 1..MAX_ITERATIONS ||
                            parallelism !in 1..MAX_PARALLELISM
                        ) {
                            throw WrongPasswordException()
                        }
                        key = deriveKeyArgon2(password, salt, memoryKib, iterations, parallelism)
                    }
                    else -> throw WrongPasswordException() // not one of our files
                }
                val prefix = header.copyOfRange(4 + SALT_LEN, 4 + SALT_LEN + PREFIX_LEN)
                val piece = getInt(header, 4 + SALT_LEN + PREFIX_LEN)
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

    /** Reads [len] bytes into [buf] from [from]: the bytes after the magic, which is already in [buf]. */
    private fun readUpTo(input: InputStream, buf: ByteArray, total: Int, from: Int): Int {
        var got = from
        while (got < total) {
            val n = input.read(buf, got, total - got)
            if (n < 0) break
            got += n
        }
        return got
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
