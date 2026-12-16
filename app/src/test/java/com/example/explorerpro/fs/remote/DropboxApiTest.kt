// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DropboxApiTest {

    @Test
    fun jsonIsAsciiOnlyAndEscapesWhatDropboxNeeds() {
        assertEquals(
            "{\"path\":\"/Fotos/caf\\u00e9 \\\"x\\\"\\\\\",\"autorename\":false,\"limit\":2000}",
            DropboxApi.json(mapOf("path" to "/Fotos/café \"x\"\\", "autorename" to false, "limit" to 2000))
        )
        assertEquals("{\"cursor\":null}", DropboxApi.json(mapOf("cursor" to null)))
        assertTrue(DropboxApi.json(mapOf("p" to "é漢")).all { it.code < 128 })
    }

    @Test
    fun theBaseFolderIsAPrefixOfEveryDropboxPath() {
        assertEquals("", DropboxApi.dropboxPath("/", "/"))
        assertEquals("", DropboxApi.dropboxPath("/", ""))
        assertEquals("/a/b", DropboxApi.dropboxPath("/", "/a/b/"))
        assertEquals("/Fotos", DropboxApi.dropboxPath("/Fotos", "/"))
        assertEquals("/Fotos/2024/x.jpg", DropboxApi.dropboxPath("/Fotos", "/2024/x.jpg"))
    }

    @Test
    fun aDropboxPathIsReadAsAPathInsideTheConnection() {
        assertEquals("/2024/x.jpg", DropboxApi.relativePath("/Fotos", "/Fotos/2024/x.jpg"))
        assertEquals("/", DropboxApi.relativePath("/Fotos", "/fotos")) // Dropbox ignores case
        assertEquals("/a.txt", DropboxApi.relativePath("/", "/a.txt"))
        assertEquals("/Other/x", DropboxApi.relativePath("/Fotos", "/Other/x"))
        val path = DropboxApi.dropboxPath("/Fotos", "/a b.txt")
        assertEquals("/a b.txt", DropboxApi.relativePath("/Fotos", path))
    }

    @Test
    fun listingEntriesBecomeFileItems() {
        val folder = mapOf(".tag" to "folder", "name" to "Fotos", "path_display" to "/Fotos")
        val file = mapOf(
            ".tag" to "file", "name" to "a.txt", "path_display" to "/Fotos/a.txt",
            "size" to 12, "server_modified" to "2015-05-12T15:50:38Z"
        )
        val folderItem = DropboxApi.item(folder, "/")!!
        assertEquals("/Fotos", folderItem.path)
        assertTrue(folderItem.isDir)

        val fileItem = DropboxApi.item(file, "/Fotos")!!
        assertEquals("/a.txt", fileItem.path)
        assertEquals(12L, fileItem.size)
        assertEquals(1431445838000L, fileItem.modified)
        assertTrue(!fileItem.isDir)
    }

    @Test
    fun deletedEntriesAreSkipped() {
        assertNull(DropboxApi.item(mapOf(".tag" to "deleted", "name" to "old", "path_display" to "/Fotos/old"), "/Fotos"))
    }

    @Test
    fun theErrorSummaryIsReadFromAnAnswer() {
        assertEquals("path/not_found/..", DropboxApi.errorSummary("{\"error_summary\": \"path/not_found/..\", \"error\": {}}"))
        assertEquals("not json", DropboxApi.errorSummary("not json"))
    }

    @Test
    fun theSignInAddressCarriesThePkceChallengeAndTheState() {
        val url = DropboxApi.authorizeUrl("key123", DropboxApi.REDIRECT_URI, "chal", "st")
        assertTrue(url.startsWith("https://www.dropbox.com/oauth2/authorize?"))
        assertTrue(url.contains("client_id=key123"))
        assertTrue(url.contains("code_challenge=chal"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("token_access_type=offline"))
        assertTrue(url.contains("state=st"))
    }

    @Test
    fun jsonCanHoldAnObjectInsideAnObject() {
        assertEquals(
            "{\"cursor\":{\"session_id\":\"AAA\",\"offset\":8388608},\"close\":false}",
            DropboxApi.sessionAppendArg("AAA", 8L * 1024 * 1024)
        )
    }

    @Test
    fun theUploadSessionArgumentsAreWhatDropboxExpects() {
        assertEquals("{\"close\":false}", DropboxApi.sessionStartArg())
        assertEquals(
            "{\"cursor\":{\"session_id\":\"S1\",\"offset\":16777216}," +
                "\"commit\":{\"path\":\"/Fotos/caf\\u00e9.mp4\",\"mode\":\"overwrite\",\"autorename\":false,\"mute\":true}}",
            DropboxApi.sessionFinishArg("S1", 16L * 1024 * 1024, "/Fotos/café.mp4")
        )
    }

    @Test
    fun theSessionIdIsReadFromTheAnswer() {
        assertEquals("pid_upload_session:ABC", DropboxApi.sessionId("{\"session_id\": \"pid_upload_session:ABC\"}"))
        assertNull(DropboxApi.sessionId("{\"session_id\": \"\"}"))
        assertNull(DropboxApi.sessionId("{}"))
        assertNull(DropboxApi.sessionId("not json"))
    }

    @Test
    fun onlyBusyOrFailingAnswersAreRepeated() {
        assertTrue(DropboxApi.isRetryable(429))
        assertTrue(DropboxApi.isRetryable(503))
        assertTrue(!DropboxApi.isRetryable(400))
        assertTrue(!DropboxApi.isRetryable(401))
        assertTrue(!DropboxApi.isRetryable(409))
    }

    @Test
    fun aPieceIsAMultipleOfFourMebibytes() {
        assertEquals(0, DropboxApi.CHUNK_SIZE % (4 * 1024 * 1024))
        assertTrue(DropboxApi.CHUNK_SIZE.toLong() < DropboxApi.SIMPLE_UPLOAD_LIMIT)
    }
}
