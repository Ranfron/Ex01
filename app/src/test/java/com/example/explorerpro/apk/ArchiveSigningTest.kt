// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class ArchiveSigningTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun zip(name: String, entries: Map<String, ByteArray>): File {
        val file = File(tmp.root, name)
        ZipOutputStream(file.outputStream()).use { out ->
            for ((entry, bytes) in entries) {
                out.putNextEntry(ZipEntry(entry))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun theThreeBundleFormatsAreRecognised() {
        assertTrue(ArchiveSigning.isArchive("game.xapk"))
        assertTrue(ArchiveSigning.isArchive("split.APKS"))
        assertTrue(ArchiveSigning.isArchive("app.apkm"))
        assertFalse(ArchiveSigning.isArchive("photo.zip"))
    }

    @Test
    fun aRebuildChangesOnlyTheReplacedApk() {
        val source = zip(
            "bundle.xapk",
            mapOf(
                "manifest.json" to "{\"package_name\":\"a.b\"}".toByteArray(),
                "base.apk" to "old apk".toByteArray(),
                "Android/obb/a.b/main.1.obb" to ByteArray(1000) { 7 },
            )
        )
        val newApk = File(tmp.root, "new.apk").apply { writeBytes("new apk".toByteArray()) }
        val out = File(tmp.root, "out.xapk")
        ArchiveSigning.rebuild(source, out, mapOf("base.apk" to newApk))

        ZipFile(out).use { zip ->
            assertArrayEquals(
                "{\"package_name\":\"a.b\"}".toByteArray(),
                zip.getInputStream(zip.getEntry("manifest.json")).readBytes()
            )
            assertArrayEquals("new apk".toByteArray(), zip.getInputStream(zip.getEntry("base.apk")).readBytes())
            assertArrayEquals(ByteArray(1000) { 7 }, zip.getInputStream(zip.getEntry("Android/obb/a.b/main.1.obb")).readBytes())
        }
        // the payload (everything that is not an APK) hashes the same before and after
        assertEquals(ArchiveSigning.payloadHashes(source), ArchiveSigning.payloadHashes(out))
    }

    @Test
    fun aChangedObbIsSeen() {
        val before = zip("p1.xapk", mapOf("main.obb" to ByteArray(10) { 1 }))
        val after = zip("p2.xapk", mapOf("main.obb" to ByteArray(10) { 2 }))
        assertFalse(ArchiveSigning.payloadHashes(before) == ArchiveSigning.payloadHashes(after))
    }

    @Test
    fun theSignedCopyNameKeepsTheExtension() {
        assertEquals("game-signed.xapk", ApkTools.outputName("game.xapk", emptyList()))
    }
}
