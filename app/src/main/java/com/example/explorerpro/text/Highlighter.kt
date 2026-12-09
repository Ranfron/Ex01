// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/**
 * Finds the parts of source code that get a colour: comments, strings, numbers, keywords and (for HTML / XML)
 * tags. One pass over the text, no regular expressions, so it is fast enough for files of a few hundred KB.
 */
object Highlighter {

    enum class Kind { KEYWORD, STRING, COMMENT, NUMBER, TAG, ATTR }

    class Token(val start: Int, val end: Int, val kind: Kind)

    /** How one family of languages is written. */
    class Profile(
        val keywords: Set<String> = emptySet(),
        val lineComment: String? = null,
        val blockStart: String? = null,
        val blockEnd: String? = null,
        val quotes: String = "\"'",
        val tripleQuotes: Boolean = false,
        val multilineQuotes: String = "", // quote characters whose strings may run over several lines
        val ignoreCase: Boolean = false,
        val markup: Boolean = false
    )

    private val jvm = setOf(
        "abstract", "as", "break", "by", "catch", "class", "companion", "const", "constructor", "continue", "data",
        "do", "else", "enum", "extends", "false", "final", "finally", "for", "fun", "if", "implements", "import",
        "in", "init", "inline", "instanceof", "interface", "internal", "is", "lateinit", "new", "null", "object",
        "open", "override", "package", "private", "protected", "public", "return", "sealed", "static", "super",
        "suspend", "switch", "this", "throw", "throws", "true", "try", "typealias", "val", "var", "void", "when",
        "while", "int", "long", "boolean", "double", "float", "char", "byte", "short", "String"
    )
    private val js = setOf(
        "async", "await", "break", "case", "catch", "class", "const", "continue", "default", "delete", "do", "else",
        "export", "extends", "false", "finally", "for", "function", "if", "import", "in", "instanceof", "let", "new",
        "null", "of", "return", "static", "super", "switch", "this", "throw", "true", "try", "typeof", "undefined",
        "var", "void", "while", "with", "yield"
    )
    private val c = setOf(
        "auto", "break", "case", "char", "class", "const", "continue", "default", "delete", "do", "double", "else",
        "enum", "extern", "false", "float", "for", "goto", "if", "include", "inline", "int", "long", "namespace",
        "new", "nullptr", "private", "protected", "public", "register", "return", "short", "signed", "sizeof",
        "static", "struct", "switch", "template", "this", "true", "typedef", "union", "unsigned", "using", "virtual",
        "void", "volatile", "while", "NULL", "define", "ifdef", "ifndef", "endif"
    )
    private val python = setOf(
        "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del", "elif", "else", "except",
        "False", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda", "None", "nonlocal", "not",
        "or", "pass", "raise", "return", "True", "try", "while", "with", "yield", "self"
    )
    private val shell = setOf(
        "if", "then", "else", "elif", "fi", "for", "while", "until", "do", "done", "case", "esac", "in", "function",
        "return", "exit", "export", "local", "echo", "set", "unset", "source", "true", "false"
    )
    private val sql = setOf(
        "select", "from", "where", "and", "or", "not", "null", "insert", "into", "values", "update", "set", "delete",
        "create", "table", "drop", "alter", "add", "index", "join", "left", "right", "inner", "outer", "on", "as",
        "group", "by", "order", "having", "limit", "distinct", "union", "primary", "key", "foreign", "references",
        "default", "case", "when", "then", "else", "end", "like", "in", "is", "between", "exists", "asc", "desc"
    )
    private val data = setOf("true", "false", "null", "yes", "no", "on", "off")

    /** C-style comments; [quotes] says which characters start a string (JavaScript also has `backticks`, over several lines). */
    private fun cLike(kw: Set<String>, quotes: String = "\"'") =
        Profile(kw, "//", "/*", "*/", quotes, multilineQuotes = "`")

    /** The profile for a file extension, or null when the file gets no colours. */
    fun profileFor(ext: String): Profile? = when (ext.lowercase()) {
        "kt", "kts", "java", "gradle", "groovy", "scala", "cs", "dart" -> cLike(jvm)
        "js", "ts", "jsx", "tsx", "mjs" -> cLike(js, "\"'`")
        "c", "cpp", "cc", "h", "hpp" -> cLike(c)
        "py" -> Profile(python, "#", quotes = "\"'", tripleQuotes = true)
        "sh", "bash" -> Profile(shell, "#", quotes = "\"'`")
        "json" -> Profile(data, quotes = "\"")
        "css" -> Profile(emptySet(), null, "/*", "*/", "\"'")
        "sql" -> Profile(sql, "--", "/*", "*/", "'\"", ignoreCase = true)
        "yml", "yaml", "toml", "properties", "ini", "conf", "cfg", "gitignore" -> Profile(data, "#", quotes = "\"'")
        "xml", "html", "htm", "svg" -> Profile(markup = true)
        else -> null
    }

    fun tokens(text: String, profile: Profile): List<Token> =
        if (profile.markup) markup(text) else code(text, profile)

    private fun isIdentStart(ch: Char) = ch.isLetter() || ch == '_'
    private fun isIdentPart(ch: Char) = ch.isLetterOrDigit() || ch == '_' || ch == '$'

    private fun code(text: String, p: Profile): List<Token> {
        val out = ArrayList<Token>()
        val n = text.length
        var i = 0
        while (i < n) {
            val ch = text[i]

            if (p.blockStart != null && text.startsWith(p.blockStart, i)) {
                val close = text.indexOf(p.blockEnd ?: "", i + p.blockStart.length)
                val end = if (close < 0 || p.blockEnd == null) n else close + p.blockEnd.length
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            if (p.lineComment != null && text.startsWith(p.lineComment, i)) {
                val nl = text.indexOf('\n', i)
                val end = if (nl < 0) n else nl
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            if (p.quotes.indexOf(ch) >= 0) {
                val end = if (p.tripleQuotes && text.startsWith("" + ch + ch + ch, i)) tripleEnd(text, i, ch) else stringEnd(text, i, ch, p.multilineQuotes.indexOf(ch) >= 0)
                out.add(Token(i, end, Kind.STRING))
                i = end
                continue
            }
            if (ch.isDigit() && (i == 0 || !isIdentPart(text[i - 1]))) {
                var j = i + 1
                while (j < n && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) {
                    // "1.5", "0xFF", "10L", "1e5": a dot only belongs to the number when a digit follows
                    if (text[j] == '.' && (j + 1 >= n || !text[j + 1].isDigit())) break
                    j++
                }
                out.add(Token(i, j, Kind.NUMBER))
                i = j
                continue
            }
            if (isIdentStart(ch)) {
                var j = i + 1
                while (j < n && isIdentPart(text[j])) j++
                val word = text.substring(i, j)
                if ((if (p.ignoreCase) word.lowercase() else word) in p.keywords) out.add(Token(i, j, Kind.KEYWORD))
                i = j
                continue
            }
            i++
        }
        return out
    }

    /** End of a string that starts at [start] with [quote]; it stops at the end of the line unless [multiline]. */
    private fun stringEnd(text: String, start: Int, quote: Char, multiline: Boolean): Int {
        var j = start + 1
        val n = text.length
        while (j < n) {
            val c = text[j]
            if (c == '\\') {
                j += 2
                continue
            }
            if (c == quote) return j + 1
            if (c == '\n' && !multiline) return j
            j++
        }
        return n
    }

    private fun tripleEnd(text: String, start: Int, quote: Char): Int {
        val close = text.indexOf("" + quote + quote + quote, start + 3)
        return if (close < 0) text.length else close + 3
    }

    private fun isNameChar(ch: Char) = ch.isLetterOrDigit() || ch == ':' || ch == '_' || ch == '.' || ch == '-'

    private fun markup(text: String): List<Token> {
        val out = ArrayList<Token>()
        val n = text.length
        var i = 0
        while (i < n) {
            if (text.startsWith("<!--", i)) {
                val close = text.indexOf("-->", i + 4)
                val end = if (close < 0) n else close + 3
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            if (text[i] == '<' && i + 1 < n && (text[i + 1].isLetter() || text[i + 1] in "/?!")) {
                var j = i + 1
                if (text[j] in "/?!") j++
                while (j < n && isNameChar(text[j])) j++
                out.add(Token(i, j, Kind.TAG))
                // attributes, up to the closing ">"
                var k = j
                while (k < n && text[k] != '>') {
                    val c = text[k]
                    if (c == '"' || c == '\'') {
                        val close = text.indexOf(c, k + 1)
                        val end = if (close < 0) n else close + 1
                        out.add(Token(k, end, Kind.STRING))
                        k = end
                    } else if (isIdentStart(c)) {
                        var m = k + 1
                        while (m < n && isNameChar(text[m])) m++
                        var peek = m
                        while (peek < n && text[peek] == ' ') peek++
                        if (peek < n && text[peek] == '=') out.add(Token(k, m, Kind.ATTR))
                        k = m
                    } else {
                        k++
                    }
                }
                i = minOf(n, k + 1)
                continue
            }
            i++
        }
        return out
    }
}
