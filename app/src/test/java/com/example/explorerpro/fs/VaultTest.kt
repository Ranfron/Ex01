package com.example.explorerpro.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class VaultTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker
    private val piece = 64 * 1024
    private val password = "correct horse ü名".toCharArray()

    private fun plain(name: String, size: Int) =
        File(folder.root, name).also { f -> f.writeBytes(ByteArray(size) { (it * 131 + size).toByte() }) }

    private fun encrypt(src: File, name: String = src.name + ".epro"): File =
        File(folder.root, name).also { Vault.encrypt(src, it, password.copyOf(), quiet, kdf = Vault.Kdf.PBKDF2) }

    private inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try {
            block()
            org.junit.Assert.fail("expected ${T::class.java.simpleName}")
        } catch (e: Throwable) {
            assertTrue("got $e", e is T)
        }
    }

    @Test
    fun everySizeRoundTripsIncludingTheEdgesOfAPiece() {
        for (size in listOf(0, 1, 15, piece - 1, piece, piece + 1, 3 * piece + 17)) {
            val src = plain("p$size.bin", size)
            val enc = encrypt(src)
            // header (32) + the data + one 16-byte tag per piece (an empty file has one piece)
            assertEquals("size $size", 32L + size + 16L * maxOf(1, (size + piece - 1) / piece), enc.length())
            val back = File(folder.root, "b$size.bin")
            Vault.decrypt(enc, back, password.copyOf(), quiet)
            assertArrayEquals("size $size", src.readBytes(), back.readBytes())
        }
    }

    @Test
    fun eachEncryptionIsDifferentAndHidesTheText() {
        val src = File(folder.root, "secret.txt").also { it.writeText("TOP-SECRET-MARKER ".repeat(100)) }
        val a = encrypt(src, "a.epro")
        val b = encrypt(src, "b.epro")
        assertFalse(a.readBytes().contentEquals(b.readBytes()))
        assertFalse(String(a.readBytes(), Charsets.ISO_8859_1).contains("TOP-SECRET"))
    }

    @Test
    fun aWrongPasswordIsRefusedAndLeavesNothing() {
        val enc = encrypt(plain("p.bin", 1000))
        val out = File(folder.root, "out.bin")
        fails<Vault.WrongPasswordException> { Vault.decrypt(enc, out, "nope".toCharArray(), quiet) }
        assertFalse(out.exists() || File(folder.root, "out.bin.part").exists())
    }

    @Test
    fun aFileThatIsNotOursIsRefused() {
        val junk = File(folder.root, "junk.epro").also { it.writeBytes(ByteArray(500) { 7 }) }
        fails<Vault.WrongPasswordException> { Vault.decrypt(junk, File(folder.root, "o"), password.copyOf(), quiet) }
        val tiny = File(folder.root, "tiny.epro").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        fails<Vault.WrongPasswordException> { Vault.decrypt(tiny, File(folder.root, "o"), password.copyOf(), quiet) }
    }

    @Test
    fun aChangedByteInALaterPieceIsDetected() {
        val enc = encrypt(plain("p.bin", 3 * piece + 17))
        RandomAccessFile(enc, "rw").use { f ->
            val at = 32L + (piece + 16) + 100
            f.seek(at)
            val b = f.read()
            f.seek(at)
            f.write(b xor 1)
        }
        val out = File(folder.root, "out.bin")
        fails<Vault.DamagedException> { Vault.decrypt(enc, out, password.copyOf(), quiet) }
        assertFalse(out.exists() || File(folder.root, "out.bin.part").exists())
    }

    @Test
    fun aFileCutShortIsDetectedEvenAtAPieceBoundary() {
        val enc = encrypt(plain("p.bin", 3 * piece + 17))
        val cutAtBoundary = File(folder.root, "cut1.epro").also { it.writeBytes(enc.readBytes().copyOf(32 + 2 * (piece + 16))) }
        fails<Vault.DamagedException> { Vault.decrypt(cutAtBoundary, File(folder.root, "o1"), password.copyOf(), quiet) }
        val cutInside = File(folder.root, "cut2.epro").also { it.writeBytes(enc.readBytes().copyOf(enc.length().toInt() - 5)) }
        fails<Vault.DamagedException> { Vault.decrypt(cutInside, File(folder.root, "o2"), password.copyOf(), quiet) }
    }

    @Test
    fun bytesAppendedToTheEndAreDetected() {
        val enc = encrypt(plain("p.bin", 3 * piece + 17))
        val longer = File(folder.root, "longer.epro").also { it.writeBytes(enc.readBytes() + ByteArray(40) { 9 }) }
        fails<Vault.DamagedException> { Vault.decrypt(longer, File(folder.root, "o"), password.copyOf(), quiet) }
    }

    @Test
    fun aChangeInTheFirstPieceLooksLikeAWrongPassword() {
        // The first piece is what the password is checked with, so a damaged first piece cannot be told from a wrong password.
        val enc = encrypt(plain("p.bin", 1000))
        val longer = File(folder.root, "longer1.epro").also { it.writeBytes(enc.readBytes() + ByteArray(40) { 9 }) }
        fails<Vault.WrongPasswordException> { Vault.decrypt(longer, File(folder.root, "o"), password.copyOf(), quiet) }
    }

    @Test
    fun aHeaderThatAsksForAbsurdWorkIsRefusedAtOnce() {
        val enc = encrypt(plain("p.bin", 100))
        RandomAccessFile(enc, "rw").use { f ->
            f.seek(28 + 4)
            f.write(byteArrayOf(0x7f, 0xff.toByte(), 0xff.toByte(), 0xff.toByte())) // two billion PBKDF2 rounds
        }
        val started = System.currentTimeMillis()
        fails<Vault.WrongPasswordException> { Vault.decrypt(enc, File(folder.root, "o"), password.copyOf(), quiet) }
        assertTrue(System.currentTimeMillis() - started < 3000)
    }

    @Test
    fun cancellingLeavesNoFileBehind() {
        val src = plain("big.bin", 3 * piece)
        val cancel = object : FileOps.Ticker {
            var n = 0L
            override fun tick(bytes: Long) {
                n += bytes
                if (n > piece) throw java.util.concurrent.CancellationException()
            }

            override fun label(name: String) {}
        }
        val out = File(folder.root, "c.epro")
        fails<java.util.concurrent.CancellationException> { Vault.encrypt(src, out, password.copyOf(), cancel) }
        assertFalse(out.exists() || File(folder.root, "c.epro.part").exists())
    }

    @Test
    fun theNamesOfEncryptedFiles() {
        assertTrue(Vault.isEncrypted("a.txt.EPRO"))
        assertFalse(Vault.isEncrypted("a.txt"))
        assertFalse(Vault.isEncrypted(".epro"))
        assertEquals("a.txt", Vault.plainName("a.txt.epro"))
        assertEquals("x.decrypted", Vault.plainName("x"))
    }

    /** The PBKDF2 round count sits in the header, after the magic (4), salt (16), nonce prefix (4) and piece size (4). */
    private fun roundsIn(f: File): Int = RandomAccessFile(f, "r").use { raf ->
        raf.seek(28)
        raf.readInt()
    }

    @Test
    fun aTypedPasswordGetsTheCurrentRoundCountAndAKeyGetsTheLowerOne() {
        val src = plain("r.bin", 100)
        val typed = encrypt(src)
        assertEquals(Vault.ROUNDS, roundsIn(typed))
        assertTrue(Vault.ROUNDS >= 600_000)
        val keyed = File(folder.root, "r.key.epro").also { Vault.encrypt(src, it, password.copyOf(), quiet, Vault.KEY_ROUNDS, kdf = Vault.Kdf.PBKDF2) }
        assertEquals(Vault.KEY_ROUNDS, roundsIn(keyed))
    }

    @Test
    fun filesMadeWithAnyEarlierRoundCountStillOpen() {
        val src = plain("old.bin", 5000)
        for (rounds in listOf(1_000, Vault.KEY_ROUNDS)) { // 150,000 is what every file before 3.17 used
            val enc = File(folder.root, "old$rounds.epro").also { Vault.encrypt(src, it, password.copyOf(), quiet, rounds) }
            val back = File(folder.root, "old$rounds.out")
            Vault.decrypt(enc, back, password.copyOf(), quiet)
            assertArrayEquals(src.readBytes(), back.readBytes())
        }
    }

    @Test
    fun aRoundCountOutOfRangeIsRefusedBeforeAnythingIsWritten() {
        val src = plain("bad.bin", 10)
        val dst = File(folder.root, "bad.epro")
        fails<IllegalArgumentException> { Vault.encrypt(src, dst, password.copyOf(), quiet, 0, kdf = Vault.Kdf.PBKDF2) }
        fails<IllegalArgumentException> { Vault.encrypt(src, dst, password.copyOf(), quiet, 50_000_000, kdf = Vault.Kdf.PBKDF2) }
        assertFalse(dst.exists())
    }
}
