// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import java.util.zip.ZipFile

/**
 * "Search inside files": finds files that contain the words typed in the search box. Plain text files are read as they
 * are. Documents that are really zipped XML (Word, Excel, PowerPoint, OpenDocument, EPUB) have their text taken out first,
 * so "the invoice that mentions GST" can be found in a .docx or a .xlsx as well.
 */
object ContentSearch {

    /** Bigger text files are skipped: reading them all would make the search crawl. */
    const val MAX_BYTES = 5L * 1024L * 1024L

    /** Documents can be bigger (pictures inside), because only their XML parts are read. */
    const val MAX_DOC_BYTES = 100L * 1024L * 1024L

    private const val SNIPPET = 120

    // limits against a "zip bomb": a small file that unpacks to gigabytes
    private const val MAX_PART_BYTES = 24L * 1024L * 1024L // one XML part
    private const val MAX_TOTAL_CHARS = 32 * 1024 * 1024 // all the text of one document
    private const val MAX_PARTS = 4000 // an EPUB has one part per chapter; this is far more than any book

    private val packedExt = setOf("docx", "docm", "xlsx", "xlsm", "pptx", "pptm", "odt", "ods", "odp", "epub")

    /** A document made of zipped XML, whose text [find] can search. */
    fun isPackedDocument(f: File): Boolean = FileKinds.ext(f.name) in packedExt

    /** The first line that matched: its number (from 1) and the start of the line. */
    class Hit(val line: Int, val snippet: String)

    /** Plain text: the line contains it (upper / lower case does not matter). "re:..." is a regular expression. */
    fun matcher(query: String): (String) -> Boolean {
        val q = query.trim()
        if (q.startsWith("re:", ignoreCase = true) && q.length > 3) {
            try {
                val p = Pattern.compile(q.substring(3), Pattern.CASE_INSENSITIVE)
                return { line -> p.matcher(line).find() }
            } catch (_: PatternSyntaxException) {
                // a half-typed expression: search for the text itself
            }
        }
        return { line -> line.contains(q, ignoreCase = true) }
    }

    private val notText = setOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.ARCHIVE, Kind.APK, Kind.PDF, Kind.DOC)

    /**
     * A file worth searching: a packed document, or a text file. Text files must not be empty or too big, and are either a
     * known text type or (unknown type) free of binary bytes.
     */
    fun looksLikeText(f: File): Boolean {
        val size = f.length()
        if (size <= 0L) return false
        if (isPackedDocument(f)) return size <= MAX_DOC_BYTES
        if (size > MAX_BYTES) return false
        if (FileKinds.ext(f.name) in FileKinds.textExt) return true
        if (FileKinds.of(f.name, false) in notText) return false
        return try {
            FileInputStream(f).use { input ->
                val buf = ByteArray(1024)
                val n = input.read(buf)
                var odd = 0
                for (i in 0 until maxOf(n, 0)) {
                    val b = buf[i].toInt() and 0xff
                    if (b == 0) return false // a zero byte: a binary file
                    if (b < 9 || (b in 14..31)) odd++
                }
                n > 0 && odd * 100 < n * 5
            }
        } catch (_: Exception) {
            false
        }
    }

    /** The first matching line of the file, or null. For a document the "lines" are its paragraphs (rows, for a spreadsheet). */
    fun find(f: File, match: (String) -> Boolean): Hit? {
        if (isPackedDocument(f)) {
            val text = documentText(f) ?: return null
            var number = 0
            for (line in text.lineSequence()) {
                number++
                if (match(line)) return Hit(number, line.trim().take(SNIPPET))
            }
            return null
        }
        try {
            f.bufferedReader(Charsets.UTF_8).use { reader ->
                var number = 0
                while (true) {
                    val line = reader.readLine() ?: return null
                    number++
                    if (match(line)) return Hit(number, line.trim().take(SNIPPET))
                }
            }
        } catch (_: Exception) {
            return null // unreadable: no match
        }
    }

    // ───────────────────────────── text out of packed documents ─────────────────────────────

    /** The text of a packed document, one paragraph (or spreadsheet row) per line; null if it cannot be read. */
    fun documentText(f: File): String? = try {
        ZipFile(f).use { zip -> extractText(zip, FileKinds.ext(f.name)) }
    } catch (_: Exception) {
        null
    }

    private fun extractText(zip: ZipFile, ext: String): String {
        val names = ArrayList<String>()
        val all = zip.entries()
        while (all.hasMoreElements() && names.size < MAX_PARTS * 4) {
            val e = all.nextElement()
            if (!e.isDirectory) names.add(e.name)
        }
        val out = StringBuilder()
        fun add(text: String) {
            if (out.length < MAX_TOTAL_CHARS) out.append(text, 0, minOf(text.length, MAX_TOTAL_CHARS - out.length))
        }

        fun parts(regex: String): List<String> {
            val r = Regex(regex, RegexOption.IGNORE_CASE)
            return names.filter { r.matches(it) }.sortedWith(naturalOrder()).take(MAX_PARTS)
        }

        when (ext) {
            "docx", "docm" -> {
                val order = listOf("word/document.xml") + parts("word/(header|footer)\\d*\\.xml") +
                    listOf("word/footnotes.xml", "word/endnotes.xml", "word/comments.xml")
                for (n in order) readPart(zip, n)?.let { add(wordText(it)) }
            }

            "pptx", "pptm" -> {
                for (n in parts("ppt/slides/slide\\d+\\.xml") + parts("ppt/notesSlides/notesSlide\\d+\\.xml")) {
                    readPart(zip, n)?.let { add(slideText(it)) }
                }
            }

            "xlsx", "xlsm" -> {
                val shared = readPart(zip, "xl/sharedStrings.xml")?.let { sharedStrings(it) } ?: emptyList()
                for (n in parts("xl/worksheets/sheet\\d+\\.xml")) readPart(zip, n)?.let { add(sheetText(it, shared)) }
            }

            "odt", "ods", "odp" -> readPart(zip, "content.xml")?.let { add(openDocumentText(it)) }

            "epub" -> {
                val chapters = names.filter {
                    !it.startsWith("META-INF/") && Regex(".*\\.(xhtml|html|htm)", RegexOption.IGNORE_CASE).matches(it)
                }.sortedWith(naturalOrder()).take(MAX_PARTS)
                for (n in chapters) readPart(zip, n)?.let { add(htmlText(it)) }
            }
        }
        return out.toString()
    }

    /** One part of the zip as text, or null when it is missing or suspiciously big. */
    private fun readPart(zip: ZipFile, name: String): String? {
        val entry = zip.getEntry(name) ?: return null
        if (entry.size > MAX_PART_BYTES) return null
        return zip.getInputStream(entry).use { readBounded(it, MAX_PART_BYTES) }
    }

    /** Reads at most [limit] bytes: a part that claims to be small but unpacks to more is dropped. */
    private fun readBounded(input: InputStream, limit: Long): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private val anyTag = Regex("<[^>]*>")
    private val cdata = Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL)

    /** Replaces markup that ends a line by a line break (or a tab), removes the other tags and reads the entities. */
    private fun plain(xml: String, lineEnds: Regex, tabs: Regex? = null, spaces: Regex? = null): String {
        var s = cdata.replace(xml) { it.groupValues[1].replace("<", "&lt;").replace(">", "&gt;") }
        s = lineEnds.replace(s, "\n")
        if (tabs != null) s = tabs.replace(s, "\t")
        if (spaces != null) s = spaces.replace(s, " ")
        s = anyTag.replace(s, "")
        return decodeEntities(s)
    }

    private val wordEnds = Regex("</w:p\\b[^>]*>|</w:tr\\b[^>]*>|<w:br\\b[^>]*/>|<w:cr\\b[^>]*/>")
    private val wordTabs = Regex("<w:tab\\b[^>]*/>|</w:tc\\b[^>]*>")
    private val wordDeleted = Regex("<w:delText\\b[^>]*>.*?</w:delText>", RegexOption.DOT_MATCHES_ALL)

    // the paragraph that ends a table cell is not a new line: the cell is, and the row stays one line
    private val wordCellEnd = Regex("</w:p>\\s*</w:tc>")

    private fun wordText(xml: String): String =
        plain(wordCellEnd.replace(wordDeleted.replace(xml, ""), "</w:tc>"), wordEnds, wordTabs).tidy()

    private val slideEnds = Regex("</a:p\\b[^>]*>|<a:br\\b[^>]*/>")

    private fun slideText(xml: String): String = plain(xml, slideEnds).tidy() + "\n"

    private val sharedItem = Regex("<si\\b[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)

    private fun sharedStrings(xml: String): List<String> =
        sharedItem.findAll(xml).map { plain(it.groupValues[1], Regex("(?!)")) }.toList()

    private val sheetRow = Regex("<row\\b[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
    private val sheetCell = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val cellType = Regex("\\bt=\"(\\w+)\"")
    private val cellValue = Regex("<v\\b[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
    private val cellInline = Regex("<is\\b[^>]*>(.*?)</is>", RegexOption.DOT_MATCHES_ALL)

    /** A spreadsheet as rows of cells separated by tabs. Numbers are kept, so an amount can be searched too. */
    private fun sheetText(xml: String, shared: List<String>): String {
        val sb = StringBuilder()
        for (row in sheetRow.findAll(xml)) {
            val cells = ArrayList<String>()
            for (cell in sheetCell.findAll(row.groupValues[1])) {
                val body = cell.groupValues[2]
                val type = cellType.find(cell.groupValues[1])?.groupValues?.get(1)
                val text = when (type) {
                    "s" -> cellValue.find(body)?.groupValues?.get(1)?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> cellInline.find(body)?.let { plain(it.groupValues[1], Regex("(?!)")) }
                    else -> cellValue.find(body)?.let { decodeEntities(it.groupValues[1]) }
                }
                if (!text.isNullOrBlank()) cells.add(text.trim())
            }
            if (cells.isNotEmpty()) sb.append(cells.joinToString("\t")).append('\n')
        }
        return sb.toString()
    }

    private val odfEnds = Regex("</text:p\\b[^>]*>|</text:h\\b[^>]*>|<text:line-break\\b[^>]*/>|</table:table-row\\b[^>]*>")
    private val odfTabs = Regex("<text:tab\\b[^>]*/>|</table:table-cell\\b[^>]*>|</table:covered-table-cell\\b[^>]*>")
    private val odfSpaces = Regex("<text:s\\b[^>]*/>")

    private val odfCellEnd = Regex("</text:p>\\s*(</table:(?:covered-)?table-cell>)")

    private fun openDocumentText(xml: String): String = plain(odfCellEnd.replace(xml, "$1"), odfEnds, odfTabs, odfSpaces).tidy()

    private val htmlHidden = Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val htmlEnds = Regex("</(p|div|h[1-6]|li|tr|blockquote|pre|section|article)\\b[^>]*>|<br\\b[^>]*/?>|</title>", RegexOption.IGNORE_CASE)

    private fun htmlText(html: String): String = plain(htmlHidden.replace(html, ""), htmlEnds).tidy()

    /** Trailing tabs and spaces of a line go, and a run of empty lines becomes one. */
    private fun String.tidy(): String =
        lines().joinToString("\n") { it.trimEnd(' ', '\t') }.replace(Regex("\n{3,}"), "\n\n").trim('\n') + "\n"

    private val numeric = Regex("&#(x?)([0-9a-fA-F]+);")
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026", "lsquo" to "\u2018", "rsquo" to "\u2019",
        "ldquo" to "\u201C", "rdquo" to "\u201D", "laquo" to "\u00AB", "raquo" to "\u00BB", "copy" to "\u00A9",
        "reg" to "\u00AE", "euro" to "\u20AC", "pound" to "\u00A3", "yen" to "\u00A5", "bull" to "\u2022", "middot" to "\u00B7"
    )

    /** &amp; &lt; &#233; &#xE9; and the usual named ones. Anything unknown is left as it is. */
    fun decodeEntities(s: String): String {
        if (s.indexOf('&') < 0) return s
        var out = numeric.replace(s) { m ->
            val code = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
            if (code != null && code in 1..0x10FFFF && code !in 0xD800..0xDFFF) String(Character.toChars(code)) else m.value
        }
        out = Regex("&([a-zA-Z]+);").replace(out) { m -> named[m.groupValues[1]] ?: m.value }
        return out
    }
}
