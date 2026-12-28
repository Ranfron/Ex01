// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ObbInstallerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun bundle(vararg entries: Pair<String, ByteArray>): File {
        val file = File(tmp.root, "game.xapk")
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun onlyRealExpansionNamesAreFound() {
        val archive = bundle(
            "main.7.com.example.game.obb" to ByteArray(10) { 1 },
            "patch.7.com.example.game.obb" to ByteArray(5) { 2 },
            "manifest.json" to "{}".toByteArray(),
            "random.obb" to ByteArray(3),
        )
        val names = ObbInstaller.expansionsIn(archive).map { it.fileName }.sorted()
        assertEquals(listOf("main.7.com.example.game.obb", "patch.7.com.example.game.obb"), names)
    }

    @Test
    fun theFilesGoToTheAppsObbFolder() {
        val root = File(tmp.root, "storage").apply { mkdirs() }
        val archive = bundle("main.7.com.example.game.obb" to ByteArray(4096) { 9 })
        assertEquals(1, ObbInstaller.install(archive, root))
        val target = File(root, "Android/obb/com.example.game/main.7.com.example.game.obb")
        assertTrue(target.isFile)
        assertEquals(4096, target.length())
        assertFalse(target.parentFile!!.listFiles()!!.any { it.name.startsWith(".") })
    }

    @Test
    fun anExistingFileIsReplacedAndNoBackupIsLeft() {
        val root = File(tmp.root, "storage2").apply { mkdirs() }
        val folder = File(root, "Android/obb/com.example.game").apply { mkdirs() }
        File(folder, "main.7.com.example.game.obb").writeBytes(ByteArray(3) { 1 })
        val archive = bundle("main.7.com.example.game.obb" to ByteArray(8) { 5 })
        ObbInstaller.install(archive, root)
        assertEquals(8L, File(folder, "main.7.com.example.game.obb").length())
        assertEquals(listOf("main.7.com.example.game.obb"), folder.list()!!.toList())
    }

    @Test
    fun anArchiveWithoutObbDoesNothing() {
        val root = File(tmp.root, "storage3").apply { mkdirs() }
        assertEquals(0, ObbInstaller.install(bundle("manifest.json" to "{}".toByteArray()), root))
        assertFalse(File(root, "Android").exists())
    }
}
