package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Searching inside documents. The fixtures in src/test/resources/docs are real files made by python-docx, openpyxl,
 * python-pptx and odfpy (reduced to the parts that hold text), plus a small EPUB.
 */
class ContentSearchDocumentsTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** Copies a fixture to a real file (the search looks at the file name's extension). */
    private fun fixture(name: String): File {
        val input = javaClass.classLoader!!.getResourceAsStream("docs/$name") ?: error("missing fixture $name")
        return File(folder.root, name).also { f -> input.use { i -> f.outputStream().use { i.copyTo(it) } } }
    }

    private fun zip(name: String, vararg parts: Pair<String, String>): File {
        val f = File(folder.root, name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((entry, text) in parts) {
                z.putNextEntry(ZipEntry(entry))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return f
    }

    private fun lineOf(f: File, words: String): Int? = ContentSearch.find(f, ContentSearch.matcher(words))?.line

    @Test
    fun wordDocumentIsFoundByParagraphAndAcrossRuns() {
        val f = fixture("sample.docx")
        assertTrue(ContentSearch.looksLikeText(f))
        // "INV-2024-0042" sits in its own bold run, in the middle of a paragraph
        assertEquals(2, lineOf(f, "INV-2024-0042"))
        assertEquals(2, lineOf(f, "invoice number is INV"))
        assertEquals(2, lineOf(f, "(GST) was Rs. 1,250"))
    }

    @Test
    fun wordTextIsDecoded() {
        val f = fixture("sample.docx")
        assertNotNull(lineOf(f, "Café & Résumé: <ok> \"quoted\""))
        assertNotNull(lineOf(f, "दुनिया 名前"))
    }

    @Test
    fun aTableRowStaysOneLineAndTheHeaderIsSearched() {
        val f = fixture("sample.docx")
        val text = ContentSearch.documentText(f)!!
        assertTrue(text.lines().contains("Item\tAmount"))
        assertTrue(text.lines().contains("Widget\t4999"))
        assertNotNull(lineOf(f, "Confidential header text"))
    }

    @Test
    fun deletedTextOfTrackedChangesIsNotSearched() {
        val f = zip(
            "tracked.docx",
            "word/document.xml" to "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>kept</w:t></w:r>" +
                "<w:del><w:r><w:delText>OLDWORD</w:delText></w:r></w:del><w:ins><w:r><w:t>NEWWORD</w:t></w:r></w:ins></w:p></w:body></w:document>"
        )
        assertNull(lineOf(f, "OLDWORD"))
        assertEquals(1, lineOf(f, "NEWWORD"))
    }

    @Test
    fun spreadsheetCellsAreReadFromSharedStringsAndNumbers() {
        val f = fixture("sample.xlsx")
        assertEquals(2, lineOf(f, "Asha\tJaipur"))
        assertEquals(2, lineOf(f, "12345.5")) // a number, not an index into the shared strings
        assertEquals(3, lineOf(f, "Ravi"))
    }

    @Test
    fun everySheetOfAWorkbookIsSearched() {
        assertNotNull(lineOf(fixture("sample.xlsx"), "secret word: zebra"))
    }

    @Test
    fun inlineAndPlainStringCellsAreRead() {
        val f = zip(
            "inline.xlsx",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row r=\"1\">" +
                "<c r=\"A1\" t=\"inlineStr\"><is><t>inline words</t></is></c><c r=\"B1\" t=\"str\"><v>formula result</v></c>" +
                "<c r=\"C1\"><v>42</v></c><c r=\"D1\"/></row></sheetData></worksheet>"
        )
        assertEquals("inline words\tformula result\t42\n", ContentSearch.documentText(f))
    }

    @Test
    fun presentationSlidesAreReadInOrder() {
        val f = fixture("sample.pptx")
        val first = lineOf(f, "Budget approved for Mumbai")!!
        val second = lineOf(f, "mentions quasar")!!
        assertTrue(first < second)
    }

    @Test
    fun openDocumentTextAndSpreadsheet() {
        val odt = fixture("sample.odt")
        assertNotNull(lineOf(odt, "buy the GreenLeaf license")) // spans in one paragraph
        assertNotNull(lineOf(odt, "Café & <tag>"))
        val ods = fixture("sample.ods")
        assertEquals(1, lineOf(ods, "alpha\tbeta\tgamma-sheet"))
    }

    @Test
    fun epubChaptersAreSearchedAndScriptsAndStylesAreNot() {
        val f = fixture("sample.epub")
        assertNotNull(lineOf(f, "lighthouse keeper said “hello”"))
        assertNotNull(lineOf(f, "Second paragraph — with & sign"))
        assertNotNull(lineOf(f, "treasure is under the oak tree"))
        assertNull(lineOf(f, "scripttext"))
        assertNull(lineOf(f, "color:red"))
    }

    @Test
    fun searchingTheDocumentTextWorksWithRegex() {
        assertEquals(2, lineOf(fixture("sample.docx"), "re:INV-\\d{4}-\\d+"))
    }

    @Test
    fun aFileThatIsNotReallyAZipGivesNullNotAnError() {
        val f = File(folder.root, "fake.docx").also { it.writeText("this is just text, not a zip") }
        assertTrue(ContentSearch.looksLikeText(f))
        assertNull(ContentSearch.documentText(f))
        assertNull(lineOf(f, "text"))
    }

    @Test
    fun aDocumentWithoutTextPartsIsSimplyEmpty() {
        val f = zip("empty.docx", "docProps/app.xml" to "<x/>")
        assertEquals("", ContentSearch.documentText(f))
        assertNull(lineOf(f, "x"))
    }

    @Test
    fun anOversizedPartIsSkippedInsteadOfBlowingUpMemory() {
        // 30 MB of text in one part compresses to a few KB: a "zip bomb" of the harmless size
        val f = File(folder.root, "bomb.docx")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml"))
            val chunk = ByteArray(1024 * 1024) { 'a'.code.toByte() }
            repeat(30) { z.write(chunk) }
            z.closeEntry()
        }
        assertTrue(f.length() < 200_000L)
        assertEquals("", ContentSearch.documentText(f))
        assertNull(lineOf(f, "aaaa"))
    }

    @Test
    fun entitiesAreDecoded() {
        assertEquals("a & b < c > d \" e ' f", ContentSearch.decodeEntities("a &amp; b &lt; c &gt; d &quot; e &apos; f"))
        assertEquals("é é €", ContentSearch.decodeEntities("&#233; &#xE9; &euro;"))
        assertEquals("a b", ContentSearch.decodeEntities("a&nbsp;b"))
        assertEquals("&unknown; &#99999999;", ContentSearch.decodeEntities("&unknown; &#99999999;"))
        assertEquals("plain", ContentSearch.decodeEntities("plain"))
    }

    @Test
    fun plainTextFilesAreStillSearchedAsBefore() {
        val f = File(folder.root, "a.txt").also { it.writeText("one\ntwo needle\n") }
        assertEquals(2, lineOf(f, "needle"))
        assertFalse(ContentSearch.isPackedDocument(f))
        assertTrue(ContentSearch.isPackedDocument(File("x.DOCX")))
    }
}
