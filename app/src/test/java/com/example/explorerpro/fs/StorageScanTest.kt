package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageScanTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun build() {
        val r = folder.root
        File(r, "big.bin").writeBytes(ByteArray(5000))
        File(r, "DCIM").mkdirs()
        File(r, "DCIM/pic.jpg").writeBytes(ByteArray(3))
        File(r, "DCIM/pic2.jpg").writeBytes(ByteArray(1000))
        File(r, "mixed").mkdirs()
        File(r, "mixed/keep.txt").writeText("hi")
        File(r, "mixed/x.tmp").writeText("t")
        File(r, "setup.apk").writeText("apk")
        File(r, "zero.dat").writeText("")
    }

    @Test
    fun totalsAreAddedUpPerKind() {
        build()
        val r = StorageScan.scan(folder.root, 3) { _, _ -> }
        assertEquals(5000L + 3 + 1000 + 2 + 1 + 3, r.bytes)
        assertEquals(7, r.files)
        assertEquals(1003L, r.bytesByKind[Kind.IMAGE.ordinal])
        assertEquals(2, r.countByKind[Kind.IMAGE.ordinal])
    }

    @Test
    fun theBiggestFilesAreListedBiggestFirstAndLimited() {
        build()
        val r = StorageScan.scan(folder.root, 3) { _, _ -> }
        assertEquals(listOf("big.bin", "pic2.jpg", "pic.jpg"), r.biggestFiles.map { it.name })
    }

    @Test
    fun theBiggestFoldersComeFromTheTopLevel() {
        build()
        val r = StorageScan.scan(folder.root, 3) { _, _ -> }
        assertEquals("big.bin", r.biggestFolders.first().first.name)
        assertTrue(r.biggestFolders.any { it.first.name == "DCIM" && it.second == 1003L })
    }

    @Test
    fun anEmptyStorageGivesZeros() {
        val r = StorageScan.scan(folder.root, 3) { _, _ -> }
        assertEquals(0L, r.bytes)
        assertEquals(0, r.files)
        assertTrue(r.biggestFiles.isEmpty())
    }

    @Test
    fun aProgressCallbackCanCancelTheScan() {
        repeat(700) { File(folder.root, "f$it").writeText("x") }
        try {
            StorageScan.scan(folder.root, 3) { _, _ -> throw java.util.concurrent.CancellationException() }
            org.junit.Assert.fail("the scan should have been cancelled")
        } catch (_: java.util.concurrent.CancellationException) {
        }
    }
}
