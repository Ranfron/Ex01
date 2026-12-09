// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.io.InputStream

class VerifyTest {

    /** A storage that only knows the files it was given. Every other call is refused. */
    private class Fake(private val items: Map<String, FileItem>) : FileSource {
        override fun list(path: String): List<FileItem> = emptyList()

        override fun stat(path: String): FileItem? = items[path]

        override fun openRead(path: String): InputStream = throw UnsupportedOperationException()

        override fun write(path: String, input: InputStream, size: Long) {
            throw UnsupportedOperationException()
        }

        override fun mkdir(path: String) {
            throw UnsupportedOperationException()
        }

        override fun delete(path: String, recursive: Boolean) {
            throw UnsupportedOperationException()
        }

        override fun close() {}
    }

    private val source = Fake(mapOf("/Sync/a.txt" to FileItem("a.txt", "/Sync/a.txt", false, 5L, 0L)))

    @Test
    fun aCopyWithTheRightSizePasses() {
        Verify.written(source, "/Sync/a.txt", 5L)
    }

    @Test
    fun aCopyWithTheWrongSizeFails() {
        assertThrows(IOException::class.java) { Verify.written(source, "/Sync/a.txt", 7L) }
    }

    @Test
    fun aMissingCopyFails() {
        assertThrows(IOException::class.java) { Verify.written(source, "/Sync/b.txt", 5L) }
    }

    @Test
    fun anUnknownSizeIsNotChecked() {
        Verify.written(source, "/Sync/b.txt", -1L)
    }
}
