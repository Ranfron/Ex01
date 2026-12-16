// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.util.Base64

/** The real server on a real socket, spoken to by hand: WebDAV methods an ordinary HTTP client cannot send. */
class WebDavServerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var server: HttpFileServer? = null
    private val auth = "Basic " + Base64.getEncoder().encodeToString(":1234".toByteArray())

    @After
    fun stop() {
        server?.stop()
    }

    private fun start(writable: Boolean = true): Pair<Int, File> {
        val root = folder.newFolder("share")
        val s = HttpFileServer(root, "1234", writable) { _, _, _ -> }
        server = s
        return s.start(0) to root
    }

    private class Answer(val status: Int, val head: String, val body: String)

    private fun call(port: Int, method: String, path: String, headers: String = "", body: String = "", authed: Boolean = true): Answer {
        val data = body.toByteArray(Charsets.UTF_8)
        val request = StringBuilder("$method $path HTTP/1.1\r\nHost: test\r\n")
        if (authed) request.append("Authorization: $auth\r\n")
        request.append(headers)
        if (data.isNotEmpty() || method == "PUT") request.append("Content-Length: ${data.size}\r\n")
        request.append("\r\n")
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 10_000
            s.getOutputStream().apply {
                write(request.toString().toByteArray(Charsets.ISO_8859_1))
                write(data)
                flush()
            }
            val text = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            val status = text.substringBefore("\r\n").split(' ')[1].toInt()
            return Answer(status, text.substringBefore("\r\n\r\n"), text.substringAfter("\r\n\r\n", ""))
        }
    }

    @Test
    fun optionsAnnouncesWebDav() {
        val (port, _) = start()
        val a = call(port, "OPTIONS", "/")
        assertEquals(200, a.status)
        assertTrue(a.head, a.head.contains("DAV: 1, 2"))
        assertTrue(a.head.contains("PROPFIND"))
    }

    @Test
    fun aReadOnlyServerSaysSoAndRefusesChanges() {
        val (port, root) = start(writable = false)
        assertTrue(call(port, "OPTIONS", "/").head.contains("DAV: 1\r\n"))
        assertEquals(403, call(port, "PUT", "/x.txt", body = "data").status)
        assertEquals(403, call(port, "MKCOL", "/d").status)
        assertFalse(File(root, "x.txt").exists())
        assertEquals(207, call(port, "PROPFIND", "/", "Depth: 1\r\n").status)
    }

    @Test
    fun nothingWorksWithoutThePin() {
        val (port, _) = start()
        assertEquals(401, call(port, "PROPFIND", "/", authed = false).status)
        assertEquals(401, call(port, "PUT", "/x.txt", body = "data", authed = false).status)
    }

    @Test
    fun propfindListsTheFolder() {
        val (port, root) = start()
        File(root, "a.txt").writeText("hello")
        File(root, "sub").mkdir()
        File(root, ".hidden").writeText("x")
        val a = call(port, "PROPFIND", "/", "Depth: 1\r\n")
        assertEquals(207, a.status)
        assertTrue(a.body, a.body.contains("<D:href>/a.txt</D:href>"))
        assertTrue(a.body.contains("<D:href>/sub/</D:href>"))
        assertTrue(a.body.contains("<D:getcontentlength>5</D:getcontentlength>"))
        assertFalse(a.body.contains(".hidden"))
        val self = call(port, "PROPFIND", "/", "Depth: 0\r\n")
        assertFalse(self.body.contains("a.txt"))
        assertEquals(404, call(port, "PROPFIND", "/missing", "Depth: 0\r\n").status)
    }

    @Test
    fun aFileCanBeSentThenReplaced() {
        val (port, root) = start()
        assertEquals(201, call(port, "PUT", "/new.txt", body = "first").status)
        assertEquals("first", File(root, "new.txt").readText())
        assertEquals(204, call(port, "PUT", "/new.txt", body = "second").status)
        assertEquals("second", File(root, "new.txt").readText())
        assertEquals("second", call(port, "GET", "/new.txt").body)
        // no scratch file stays behind
        assertEquals(listOf("new.txt"), root.list()!!.toList())
    }

    @Test
    fun aFileCannotGoIntoAFolderThatDoesNotExist() {
        val (port, root) = start()
        assertEquals(409, call(port, "PUT", "/nope/x.txt", body = "data").status)
        assertFalse(File(root, "nope").exists())
    }

    @Test
    fun foldersAreMadeAndDeleted() {
        val (port, root) = start()
        assertEquals(201, call(port, "MKCOL", "/docs").status)
        assertTrue(File(root, "docs").isDirectory)
        assertEquals(405, call(port, "MKCOL", "/docs").status)
        assertEquals(409, call(port, "MKCOL", "/a/b").status)
        File(root, "docs/inner.txt").writeText("x")
        assertEquals(204, call(port, "DELETE", "/docs").status)
        assertFalse(File(root, "docs").exists())
        assertEquals(404, call(port, "DELETE", "/docs").status)
        assertEquals(403, call(port, "DELETE", "/").status)
    }

    @Test
    fun moveAndCopyKeepOrRemoveTheSource() {
        val (port, root) = start()
        File(root, "a.txt").writeText("A")
        assertEquals(201, call(port, "COPY", "/a.txt", "Destination: http://test/b.txt\r\n").status)
        assertEquals("A", File(root, "b.txt").readText())
        assertTrue(File(root, "a.txt").exists())
        assertEquals(201, call(port, "MOVE", "/a.txt", "Destination: /c%20d.txt\r\n").status)
        assertFalse(File(root, "a.txt").exists())
        assertEquals("A", File(root, "c d.txt").readText())
    }

    @Test
    fun overwriteFalseProtectsAnExistingFile() {
        val (port, root) = start()
        File(root, "a.txt").writeText("A")
        File(root, "b.txt").writeText("B")
        assertEquals(412, call(port, "COPY", "/a.txt", "Destination: /b.txt\r\nOverwrite: F\r\n").status)
        assertEquals("B", File(root, "b.txt").readText())
        assertEquals(204, call(port, "COPY", "/a.txt", "Destination: /b.txt\r\nOverwrite: T\r\n").status)
        assertEquals("A", File(root, "b.txt").readText())
    }

    @Test
    fun aFolderCanBeCopiedUnderANewName() {
        val (port, root) = start()
        File(root, "src").mkdir()
        File(root, "src/x.txt").writeText("X")
        assertEquals(201, call(port, "COPY", "/src", "Destination: /dst\r\n").status)
        assertEquals("X", File(root, "dst/x.txt").readText())
        assertEquals(listOf("dst", "src"), root.list()!!.sorted())
    }

    @Test
    fun nothingOutsideTheSharedFolderCanBeReachedOrChanged() {
        val (port, root) = start()
        val outside = File(root.parentFile, "evil.txt")
        assertEquals(403, call(port, "PUT", "/../evil.txt", body = "x").status)
        assertFalse(outside.exists())
        File(root, "a.txt").writeText("A")
        assertEquals(403, call(port, "MOVE", "/a.txt", "Destination: /../moved.txt\r\n").status)
        assertTrue(File(root, "a.txt").exists())
        assertEquals(403, call(port, "COPY", "/a.txt", "Destination: /%2e%2e/copy.txt\r\n").status)
        assertFalse(File(root.parentFile, "copy.txt").exists())
    }

    @Test
    fun aFolderCannotBeMovedIntoItself() {
        val (port, root) = start()
        File(root, "d").mkdir()
        assertEquals(403, call(port, "MOVE", "/d", "Destination: /d/inside\r\n").status)
        assertTrue(File(root, "d").isDirectory)
    }

    @Test
    fun lockAndUnlockAreAcceptedForClientsThatNeedThem() {
        val (port, _) = start()
        val lock = call(port, "LOCK", "/x.txt")
        assertEquals(200, lock.status)
        assertTrue(lock.head.contains("Lock-Token: <opaquelocktoken:"))
        assertEquals(204, call(port, "UNLOCK", "/x.txt").status)
    }
}
