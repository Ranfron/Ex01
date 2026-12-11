// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val container = """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private val opf3 = """<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Tom &amp; Jerry</dc:title><dc:creator>A. Writer</dc:creator></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="c1" href="text/ch%201.xhtml" media-type="application/xhtml+xml"/><item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/><item id="css" href="style.css" media-type="text/css"/></manifest><spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>"""

    private val nav3 = """<html xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="text/ch%201.xhtml">One</a></li><li><a href="text/ch2.xhtml#part">Two <b>part</b></a></li></ol></nav></body></html>"""

    private val opf2 = """<package version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Old Book</dc:title></metadata><manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="a" href="a.html" media-type="application/xhtml+xml"/></manifest><spine toc="ncx"><itemref idref="a"/></spine></package>"""

    private val ncx = """<ncx><navMap><navPoint id="n1"><navLabel><text>Start</text></navLabel><content src="a.html"/></navPoint><navPoint id="n2"><navLabel><text>Next</text></navLabel><content src="a.html#x"/></navPoint></navMap></ncx>"""

    private fun reader(files: Map<String, String>): (String) -> String? = { name -> files[name] }

    private fun zipOf(vararg entries: Pair<String, String>): File {
        val f = tmp.newFile("book.epub")
        ZipOutputStream(FileOutputStream(f)).use { z ->
            for ((name, text) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return f
    }

    @Test
    fun readsAnEpub3WithANavigationDocument() {
        val book = Epub.parse(reader(mapOf("META-INF/container.xml" to container, "OEBPS/content.opf" to opf3, "OEBPS/nav.xhtml" to nav3)))
        assertEquals("Tom & Jerry", book.title)
        assertEquals("A. Writer", book.author)
        assertEquals(listOf("OEBPS/text/ch 1.xhtml", "OEBPS/text/ch2.xhtml"), book.chapters)
        assertEquals(2, book.toc.size)
        assertEquals("One", book.toc[0].title)
        assertEquals("OEBPS/text/ch 1.xhtml", book.toc[0].path)
        assertNull(book.toc[0].fragment)
        assertEquals("Two part", book.toc[1].title)
        assertEquals("part", book.toc[1].fragment)
        assertEquals("text/css", book.mimeFor("OEBPS/style.css"))
        assertEquals("image/png", book.mimeFor("OEBPS/pic.png"))
    }

    @Test
    fun readsAnEpub2WithAnNcxFile() {
        val book = Epub.parse(reader(mapOf("META-INF/container.xml" to container.replace("OEBPS/content.opf", "content.opf"), "content.opf" to opf2, "toc.ncx" to ncx)))
        assertEquals("Old Book", book.title)
        assertNull(book.author)
        assertEquals(listOf("a.html"), book.chapters)
        assertEquals(2, book.toc.size)
        assertEquals("Start", book.toc[0].title)
        assertEquals("a.html", book.toc[0].path)
        assertEquals("Next", book.toc[1].title)
        assertEquals("x", book.toc[1].fragment)
    }

    @Test(expected = java.io.IOException::class)
    fun aBookWithoutAContainerIsRefused() {
        Epub.parse(reader(emptyMap()))
    }

    @Test
    fun pathsAreFoldedAndDecoded() {
        assertEquals("OEBPS/img/a b.png", Epub.resolve("OEBPS/text", "../img/a%20b.png#f"))
        assertEquals("a.html", Epub.resolve("", "a.html"))
        assertEquals("x/y.html", Epub.resolve("OEBPS", "/x/y.html"))
        assertEquals("a+b.txt", Epub.resolve("", "a+b.txt"))
        assertEquals("c.txt", Epub.resolve("a", "../../c.txt"))
    }

    @Test
    fun entitiesAreDecoded() {
        assertEquals("Tom & Jerry \u00e9 A &unknown;", Epub.decode("Tom &amp; Jerry &#233; &#x41; &unknown;"))
    }

    @Test
    fun styleGoesBeforeTheEndOfTheHeadOrTheBody() {
        assertEquals(
            "<html><head><title>x</title><style>b{}</style></head><body>hi</body></html>",
            Epub.injectStyle("<html><head><title>x</title></head><body>hi</body></html>", "b{}")
        )
        assertEquals("<html><style>b{}</style><body>x</body></html>", Epub.injectStyle("<html><body>x</body></html>", "b{}"))
        assertEquals("<style>b{}</style>plain", Epub.injectStyle("plain", "b{}"))
    }

    @Test
    fun readsARealZip() {
        val file = zipOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf3,
            "OEBPS/nav.xhtml" to nav3,
            "OEBPS/text/ch 1.xhtml" to "<p>1</p>",
            "OEBPS/text/ch2.xhtml" to "<p>2</p>"
        )
        val book = Epub.read(file)
        assertEquals("Tom & Jerry", book.title)
        assertEquals(2, book.chapters.size)
    }

    @Test(expected = UnsafeEpubException::class)
    fun aPathThatLeavesTheArchiveIsRefused() {
        Epub.validate(zipOf("../evil.txt" to "x"))
    }

    @Test
    fun badNamesAreRefusedAndGoodOnesPass() {
        assertEquals("OEBPS/a.xhtml", Epub.validateName("OEBPS/a.xhtml", false))
        assertEquals("OEBPS", Epub.validateName("OEBPS/", true))
        for (bad in listOf("/abs.txt", "a\\b.txt", "C:/x.txt", "a/../b.txt", "a//b.txt")) {
            val refused = try {
                Epub.validateName(bad, false)
                false
            } catch (e: UnsafeEpubException) {
                true
            }
            assertTrue("$bad should be refused", refused)
        }
    }
}
