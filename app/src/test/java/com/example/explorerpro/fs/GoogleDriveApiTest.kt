// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.example.explorerpro.fs.remote.DropboxApi
import com.example.explorerpro.fs.remote.GoogleDriveApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleDriveApiTest {

    private fun child(id: String, name: String, created: String) =
        GoogleDriveApi.Child(id, name, false, 1L, 0L, created)

    @Test
    fun quotesInANameCannotChangeTheQuery() {
        assertEquals("a\\' or \\\\", GoogleDriveApi.escape("a' or \\"))
    }

    @Test
    fun namesakesGetTheirOwnPathInAStableOrder() {
        val names = GoogleDriveApi.uniqueNames(listOf(child("2", "a.txt", "2026-02"), child("1", "a.txt", "2026-01")))
        assertEquals("1", names["a.txt"]!!.id)
        assertEquals("2", names["a (1).txt"]!!.id)
    }

    @Test
    fun googleDocumentsAreLeftOutAndSlashesDoNotSplitNames() {
        assertNull(GoogleDriveApi.child(mapOf("id" to "1", "name" to "d", "mimeType" to "application/vnd.google-apps.document")))
        val file = GoogleDriveApi.child(mapOf("id" to "1", "name" to "a/b", "mimeType" to "text/plain", "size" to "7"))!!
        assertEquals("a∕b", file.name)
        assertEquals(7L, file.size)
    }

    @Test
    fun theRangeHeaderSaysWhereToGoOn() {
        assertEquals(0L, GoogleDriveApi.received(null))
        assertEquals(1000L, GoogleDriveApi.received("bytes=0-999"))
    }

    @Test
    fun listsBecomeJsonArrays() {
        assertEquals("{\"parents\":[\"x\"]}", DropboxApi.json(mapOf("parents" to listOf("x"))))
    }
}
