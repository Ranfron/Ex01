// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavTest {

    @Test
    fun theDateIsInGmtLikeHttp() {
        assertEquals("Thu, 01 Jan 1970 00:00:00 GMT", WebDav.httpDate(0))
        assertEquals("1970-01-01T00:00:00Z", WebDav.isoDate(0))
    }

    @Test
    fun depthIsZeroOrOne() {
        assertEquals(0, WebDav.depth("0"))
        assertEquals(1, WebDav.depth("1"))
        assertEquals(1, WebDav.depth("infinity"))
        assertEquals(1, WebDav.depth(null))
    }

    @Test
    fun methodsAreSortedIntoReadAndWrite() {
        assertTrue(WebDav.isDavMethod("PROPFIND"))
        assertTrue(WebDav.isDavMethod("MKCOL"))
        assertFalse(WebDav.isDavMethod("GET"))
        assertFalse(WebDav.isDavMethod("POST"))
        assertTrue("PUT" in WebDav.writeMethods)
        assertFalse("PROPFIND" in WebDav.writeMethods)
    }

    @Test
    fun aFolderAndAFileAreDescribed() {
        val xml = WebDav.multistatus(
            listOf(
                WebDav.Resource("/docs/", "docs", true, 0, 0, ""),
                WebDav.Resource("/docs/a%20&b.txt", "a &b.txt", false, 12, 0, "text/plain")
            )
        )
        assertTrue(xml.contains("<D:multistatus xmlns:D=\"DAV:\">"))
        assertTrue(xml.contains("<D:href>/docs/</D:href>"))
        assertTrue(xml.contains("<D:collection/>"))
        assertTrue(xml.contains("<D:href>/docs/a%20&amp;b.txt</D:href>"))
        assertTrue(xml.contains("<D:displayname>a &amp;b.txt</D:displayname>"))
        assertTrue(xml.contains("<D:getcontentlength>12</D:getcontentlength>"))
        assertTrue(xml.contains("<D:getcontenttype>text/plain</D:getcontenttype>"))
        // a folder has no size or type
        assertEquals(1, Regex("getcontentlength").findAll(xml).count() / 2)
    }

    @Test
    fun theDestinationCanBeAFullUrlOrAPath() {
        assertEquals("/a b/c.txt", WebDav.destinationPath("http://192.168.1.5:8080/a%20b/c.txt"))
        assertEquals("/x/y", WebDav.destinationPath("/x/y"))
        assertEquals("/plus+sign", WebDav.destinationPath("/plus+sign"))
        assertNull(WebDav.destinationPath(null))
        assertNull(WebDav.destinationPath("  "))
        assertNull(WebDav.destinationPath("http://[bad"))
    }

    @Test
    fun theLockAnswerCarriesTheToken() {
        val xml = WebDav.lockAnswer("opaquelocktoken:abc", "me & you")
        assertTrue(xml.contains("<D:href>opaquelocktoken:abc</D:href>"))
        assertTrue(xml.contains("<D:owner>me &amp; you</D:owner>"))
    }
}
