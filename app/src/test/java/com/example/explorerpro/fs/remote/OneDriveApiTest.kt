// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneDriveApiTest {

    private val root = "https://graph.microsoft.com/v1.0/me/drive/root"

    @Test
    fun drivePathsStayInsideTheFolderOfTheConnection() {
        assertEquals("", OneDriveApi.drivePath("/", "/"))
        assertEquals("/a/b.txt", OneDriveApi.drivePath("/", "/a/b.txt"))
        assertEquals("/Docs/a", OneDriveApi.drivePath("/Docs", "/a"))
        assertEquals("/Docs", OneDriveApi.drivePath("Docs/", ""))
    }

    @Test
    fun addressesUseTheGraphPathSyntax() {
        assertEquals(root, OneDriveApi.itemUrl(""))
        assertEquals("$root/children", OneDriveApi.itemUrl("", "children"))
        assertEquals("$root:/a/b", OneDriveApi.itemUrl("/a/b"))
        assertEquals("$root:/a:/content", OneDriveApi.itemUrl("/a", "content"))
    }

    @Test
    fun namesWithSpecialCharactersStayNames() {
        assertEquals("My%20Files/a%23b%3F%25.txt", OneDriveApi.encodePath("/My Files/a#b?%.txt"))
        assertEquals("1%2B1", OneDriveApi.encodePath("1+1"))
    }

    @Test
    fun theSignInAddressCarriesTheChallengeAndState() {
        val url = OneDriveApi.authorizeUrl("id-1", OneDriveApi.REDIRECT_URI, "abc", "st")
        assertTrue(url.startsWith(OneDriveApi.AUTHORIZE + "?client_id=id-1&"))
        assertTrue("code_challenge=abc&code_challenge_method=S256" in url)
        assertTrue("redirect_uri=explorerpro-onedrive%3A%2F%2Fauth" in url)
        assertTrue("scope=Files.ReadWrite%20User.Read%20offline_access" in url)
        assertTrue(url.endsWith("&state=st"))
    }

    @Test
    fun requestBodiesAreJson() {
        val folder = MiniJson.parse(OneDriveApi.newFolderArg("नया \"फ़ोल्डर\"")) as Map<*, *>
        assertEquals("नया \"फ़ोल्डर\"", folder["name"])
        assertTrue((folder["folder"] as Map<*, *>).isEmpty())
        assertEquals("fail", folder["@microsoft.graph.conflictBehavior"])
        val move = MiniJson.parse(OneDriveApi.moveArg("b.txt", "ID!1")) as Map<*, *>
        assertEquals("ID!1", (move["parentReference"] as Map<*, *>)["id"])
        val session = MiniJson.parse(OneDriveApi.sessionArg("big.bin")) as Map<*, *>
        assertEquals("replace", (session["item"] as Map<*, *>)["@microsoft.graph.conflictBehavior"])
    }

    @Test
    fun piecesFollowGraphsRules() {
        assertEquals(0, OneDriveApi.CHUNK_SIZE % (320 * 1024))
        assertTrue(OneDriveApi.CHUNK_SIZE < 60 * 1024 * 1024)
        assertEquals("bytes 0-25/128", OneDriveApi.contentRange(0L, 26, 128L))
        assertEquals("bytes 101-127/128", OneDriveApi.contentRange(101L, 27, 128L))
    }

    @Test
    fun onlyBusyOrFailingAnswersAreRepeated() {
        assertTrue(OneDriveApi.isRetryable(429))
        assertTrue(OneDriveApi.isRetryable(503))
        assertFalse(OneDriveApi.isRetryable(401))
        assertFalse(OneDriveApi.isRetryable(409))
        assertFalse(OneDriveApi.isRetryable(507))
    }

    @Test
    fun itemsAreReadFromAnAnswer() {
        val file = MiniJson.parse("""{"name":"a.txt","size":26,"file":{},"lastModifiedDateTime":"1970-01-01T00:00:01Z"}""") as Map<*, *>
        assertEquals(FileItem("a.txt", "/d/a.txt", false, 26L, 1000L), OneDriveApi.item(file, "/d/a.txt"))
        val folder = MiniJson.parse("""{"name":"d","size":500,"folder":{"childCount":2}}""") as Map<*, *>
        assertEquals(FileItem("d", "/d", true, 0L, 0L), OneDriveApi.item(folder, "/d"))
        val notebook = MiniJson.parse("""{"name":"notes","package":{"type":"oneNote"}}""") as Map<*, *>
        assertNull(OneDriveApi.item(notebook, "/notes"))
    }

    @Test
    fun answersThatAreNotWhatWasAskedForGiveNothing() {
        assertEquals("https://up.example/x", OneDriveApi.uploadUrl("""{"uploadUrl":"https://up.example/x"}"""))
        assertNull(OneDriveApi.uploadUrl("""{"uploadUrl":"http://up.example/x"}"""))
        assertNull(OneDriveApi.uploadUrl("not json"))
        assertEquals("ABC", OneDriveApi.id("""{"id":"ABC"}"""))
        assertNull(OneDriveApi.id("{}"))
        assertEquals("itemNotFound: gone", OneDriveApi.errorMessage("""{"error":{"code":"itemNotFound","message":"gone"}}"""))
        assertEquals("plain text", OneDriveApi.errorMessage("plain text"))
    }
}
