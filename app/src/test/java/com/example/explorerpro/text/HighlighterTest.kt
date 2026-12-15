package com.example.explorerpro.text

import com.example.explorerpro.text.Highlighter.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class HighlighterTest {

    /** (text, kind) of every coloured piece. */
    private fun pieces(ext: String, src: String): List<Pair<String, Kind>> =
        Highlighter.tokens(src, Highlighter.profileFor(ext)!!).map { src.substring(it.start, it.end) to it.kind }

    private fun has(l: List<Pair<String, Kind>>, text: String, kind: Kind) = (text to kind) in l

    @Test
    fun kotlinKeywordsNumbersAndComments() {
        val p = pieces("kt", "fun main() { val x = 42 // note\n val s = \"a // not comment\" /* blk */ }")
        assertTrue(has(p, "fun", Kind.KEYWORD) && has(p, "val", Kind.KEYWORD))
        assertTrue(has(p, "42", Kind.NUMBER))
        assertTrue(has(p, "// note", Kind.COMMENT))
        assertTrue(has(p, "\"a // not comment\"", Kind.STRING))
        assertTrue(has(p, "/* blk */", Kind.COMMENT))
        assertFalse(p.any { it.first == "// not comment\"" })
    }

    @Test
    fun wordsAndNumbersInsideNamesAreNotColoured() {
        assertTrue(pieces("kt", "val interface2 = 1").none { it.first == "interface2" })
        assertTrue(pieces("kt", "classify").isEmpty())
        assertTrue(pieces("kt", "var a1 = 2").none { it.first == "1" })
    }

    @Test
    fun numberForms() {
        assertTrue(has(pieces("kt", "1.5"), "1.5", Kind.NUMBER))
        assertTrue(has(pieces("kt", "0xFF"), "0xFF", Kind.NUMBER))
        assertTrue(has(pieces("kt", "10L"), "10L", Kind.NUMBER))
        assertTrue(has(pieces("kt", "a(1).b"), "1", Kind.NUMBER)) // the dot of a call is not part of the number
    }

    @Test
    fun stringsKeepEscapesAndEndAtTheEndOfTheLine() {
        val escaped = pieces("kt", "val s = \"a\\\"b\" + 1")
        assertTrue(has(escaped, "\"a\\\"b\"", Kind.STRING) && has(escaped, "1", Kind.NUMBER))
        val open = pieces("kt", "val s = \"abc\nval t = 1")
        assertTrue(has(open, "\"abc", Kind.STRING) && has(open, "1", Kind.NUMBER))
    }

    @Test
    fun anUnclosedBlockCommentRunsToTheEnd() {
        assertTrue(has(pieces("kt", "a /* never closed\nmore"), "/* never closed\nmore", Kind.COMMENT))
    }

    @Test
    fun pythonTripleQuotesAndJavascriptTemplates() {
        val py = pieces("py", "def f(x):\n    \"\"\"doc\nstring\"\"\"  # c\n    return None")
        assertTrue(has(py, "\"\"\"doc\nstring\"\"\"", Kind.STRING) && has(py, "# c", Kind.COMMENT))
        assertTrue(has(py, "def", Kind.KEYWORD) && has(py, "None", Kind.KEYWORD))
        val js = pieces("js", "const t = `a\nb`; // x")
        assertTrue(has(js, "`a\nb`", Kind.STRING) && has(js, "// x", Kind.COMMENT))
    }

    @Test
    fun jsonAndSql() {
        val json = pieces("json", "{\"a\": [1, 2.5, true, null], \"b\": \"x\"}")
        assertTrue(has(json, "\"a\"", Kind.STRING) && has(json, "2.5", Kind.NUMBER) && has(json, "true", Kind.KEYWORD))
        val sql = pieces("sql", "SELECT name FROM t WHERE id = 5 -- c\n")
        assertTrue(has(sql, "SELECT", Kind.KEYWORD) && has(sql, "FROM", Kind.KEYWORD)) // upper case counts
        assertTrue(has(sql, "-- c", Kind.COMMENT) && has(sql, "5", Kind.NUMBER))
    }

    @Test
    fun htmlTagsAttributesStringsAndComments() {
        val html = pieces("html", "<!-- hi --><div class=\"a b\" id='x'>text 12 < 3</div><br/>")
        assertTrue(has(html, "<!-- hi -->", Kind.COMMENT))
        assertTrue(has(html, "<div", Kind.TAG) && has(html, "</div", Kind.TAG) && has(html, "<br", Kind.TAG))
        assertTrue(has(html, "class", Kind.ATTR) && has(html, "\"a b\"", Kind.STRING) && has(html, "'x'", Kind.STRING))
        assertTrue(html.none { it.first.contains("text") || it.first == "12" }) // the text between tags stays plain
        assertEquals(3, html.count { it.second == Kind.TAG }) // "< 3" is not a tag
    }

    @Test
    fun onlyKnownFileTypesGetColours() {
        assertNull(Highlighter.profileFor("png"))
        assertNull(Highlighter.profileFor("md"))
        assertNotNull(Highlighter.profileFor("KT"))
    }

    @Test
    fun piecesAreInOrderNeverOverlapAndStayInsideTheText() {
        val big = ("fun a() { val s = \"x\" // c\n val n = 12 /* b */ }\n").repeat(2000)
        var end = 0
        for (t in Highlighter.tokens(big, Highlighter.profileFor("kt")!!)) {
            assertTrue(t.start >= end && t.end > t.start && t.end <= big.length)
            end = t.end
        }
    }

    @Test
    fun randomJunkNeverCrashesAndAlwaysGivesValidRanges() {
        val rnd = Random(7)
        val alphabet = "ab1 \n\"'`/*#<>=\\-!?.x0"
        for (ext in listOf("kt", "py", "html", "json", "sql", "css", "sh", "yml")) {
            repeat(300) {
                val s = String(CharArray(rnd.nextInt(120)) { alphabet[rnd.nextInt(alphabet.length)] })
                var end = 0
                for (t in Highlighter.tokens(s, Highlighter.profileFor(ext)!!)) {
                    assertTrue("$ext: ${s.replace("\n", "\\n")}", t.start >= end && t.end > t.start && t.end <= s.length)
                    end = t.end
                }
            }
        }
    }
}
