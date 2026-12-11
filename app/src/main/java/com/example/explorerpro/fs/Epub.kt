// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipFile

/** An EPUB that failed the safety checks (too big, too many entries, a path that leaves the archive, a zip bomb). */
class UnsafeEpubException(message: String) : IOException(message)

/**
 * An EPUB book: its title, the chapters in reading order and the table of contents. The book is a zip of XHTML pages; this
 * class only reads the package file (OPF) and the contents list. The pages themselves are served to a WebView from the
 * zip as they are asked for. The parsing is plain text matching, so it runs in unit tests and needs no XML library.
 */
class Epub(
    val title: String,
    val author: String?,
    /** Zip paths of the chapters, in reading order. */
    val chapters: List<String>,
    val toc: List<TocEntry>,
    private val mimeByPath: Map<String, String>
) {
    class TocEntry(val title: String, val path: String, val fragment: String?)

    fun mimeFor(path: String): String = mimeByPath[path] ?: guessMime(path)

    private class Item(val path: String, val mime: String, val props: List<String>)

    companion object {
        const val MAX_SOURCE_BYTES = 512L * 1024L * 1024L
        const val MAX_EXPANDED_BYTES = 512L * 1024L * 1024L
        const val MAX_ENTRY_BYTES = 64L * 1024L * 1024L
        const val MAX_ENTRIES = 10_000
        const val MAX_COMPRESSION_RATIO = 100L
        private const val RATIO_CHECK_FROM_BYTES = 1_048_576L
        private const val MAX_TEXT_BYTES = 8L * 1024L * 1024L

        private val OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        private val FULL_PATH = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        private val ITEM = Regex("<item\\b([^>]*)>", RegexOption.IGNORE_CASE)
        private val ITEMREF = Regex("<itemref\\b([^>]*)>", RegexOption.IGNORE_CASE)
        private val SPINE = Regex("<spine\\b([^>]*)>", RegexOption.IGNORE_CASE)
        private val ATTRIBUTE = Regex("([A-Za-z_:][\\w:.-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        private val NAV_TOC = Regex("<nav\\b[^>]*epub:type\\s*=\\s*[\"'][^\"']*\\btoc\\b[^\"']*[\"'][^>]*>(.*?)</nav>", OPTIONS)
        private val NAV_ANY = Regex("<nav\\b[^>]*>(.*?)</nav>", OPTIONS)
        private val ANCHOR = Regex("<a\\b([^>]*)>(.*?)</a>", OPTIONS)
        private val NCX_POINT = Regex(
            "<navLabel>\\s*<text>(.*?)</text>\\s*</navLabel>\\s*<content\\b[^>]*?\\bsrc\\s*=\\s*[\"']([^\"']*)[\"']",
            OPTIONS
        )
        private val TAG = Regex("<[^>]*>")
        private val SPACES = Regex("\\s+")
        private val ENTITY = Regex("&(#[xX]?[0-9A-Fa-f]+|[A-Za-z]+);")
        private val HEAD_END = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
        private val BODY_START = Regex("<body\\b", RegexOption.IGNORE_CASE)

        /** Checks the zip, then reads the book. Throws [UnsafeEpubException] for a file that fails a safety limit. */
        fun read(file: File): Epub {
            validate(file)
            return ZipFile(file).use { zip ->
                parse { name ->
                    zip.getEntry(name)?.let { e ->
                        if (e.size > MAX_TEXT_BYTES) null else zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
                    }
                }
            }
        }

        /** The reading part, on its own: [readText] gives the text of a zip entry, or null when there is none. */
        fun parse(readText: (String) -> String?): Epub {
            val container = readText("META-INF/container.xml")
                ?: throw IOException("This is not an EPUB: META-INF/container.xml is missing")
            val rootfile = FULL_PATH.find(container)?.groupValues?.get(1)
                ?: throw IOException("The EPUB does not name its package file")
            val opfPath = resolve("", rootfile)
            val opf = readText(opfPath) ?: throw IOException("The EPUB package file is missing: $opfPath")
            val base = opfPath.substringBeforeLast('/', "")

            val items = LinkedHashMap<String, Item>()
            for (m in ITEM.findAll(opf)) {
                val a = attributes(m.groupValues[1])
                val id = a["id"] ?: continue
                val href = a["href"] ?: continue
                val props = a["properties"].orEmpty().split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
                items[id] = Item(resolve(base, href), a["media-type"].orEmpty(), props)
            }
            val chapters = ArrayList<String>()
            for (m in ITEMREF.findAll(opf)) {
                val idref = attributes(m.groupValues[1])["idref"] ?: continue
                items[idref]?.let { chapters.add(it.path) }
            }
            if (chapters.isEmpty()) throw IOException("The EPUB has no chapters")

            val title = firstText(opf, "dc:title") ?: ""
            val author = firstText(opf, "dc:creator")
            val mimes = HashMap<String, String>()
            for (item in items.values) if (item.mime.isNotEmpty()) mimes[item.path] = item.mime
            return Epub(title, author, chapters, readToc(readText, opf, items), mimes)
        }

        /** The contents list: the EPUB 3 navigation document when there is one, else the EPUB 2 NCX file. */
        private fun readToc(readText: (String) -> String?, opf: String, items: Map<String, Item>): List<TocEntry> {
            val nav = items.values.firstOrNull { "nav" in it.props }
            if (nav != null) {
                val entries = readText(nav.path)?.let { parseNav(it, nav.path.substringBeforeLast('/', "")) }.orEmpty()
                if (entries.isNotEmpty()) return entries
            }
            val ncxId = attributes(SPINE.find(opf)?.groupValues?.get(1).orEmpty())["toc"]
            val ncx = ncxId?.let { items[it] } ?: items.values.firstOrNull { it.mime == "application/x-dtbncx+xml" }
            if (ncx != null) {
                return readText(ncx.path)?.let { parseNcx(it, ncx.path.substringBeforeLast('/', "")) }.orEmpty()
            }
            return emptyList()
        }

        internal fun parseNav(text: String, dir: String): List<TocEntry> {
            val block = NAV_TOC.find(text)?.groupValues?.get(1) ?: NAV_ANY.find(text)?.groupValues?.get(1) ?: return emptyList()
            val out = ArrayList<TocEntry>()
            for (m in ANCHOR.findAll(block)) {
                val href = attributes(m.groupValues[1])["href"] ?: continue
                entry(stripTags(m.groupValues[2]), dir, href)?.let { out.add(it) }
            }
            return out
        }

        internal fun parseNcx(text: String, dir: String): List<TocEntry> {
            val out = ArrayList<TocEntry>()
            for (m in NCX_POINT.findAll(text)) {
                entry(stripTags(m.groupValues[1]), dir, decode(m.groupValues[2]))?.let { out.add(it) }
            }
            return out
        }

        private fun entry(label: String, dir: String, href: String): TocEntry? {
            if (label.isBlank() || href.startsWith("#")) return null
            val fragment = href.substringAfter('#', "").ifEmpty { null }
            return TocEntry(label, resolve(dir, href), fragment)
        }

        /** The attributes of a tag as name -> value, with the names in lower case and the entities decoded. */
        internal fun attributes(text: String): Map<String, String> {
            val out = HashMap<String, String>()
            for (m in ATTRIBUTE.findAll(text)) {
                out[m.groupValues[1].lowercase()] = decode(m.groupValues[2].ifEmpty { m.groupValues[3] })
            }
            return out
        }

        private fun firstText(xml: String, tag: String): String? {
            val name = Regex.escape(tag)
            val found = Regex("<$name\\b[^>]*>(.*?)</$name>", OPTIONS).find(xml) ?: return null
            return stripTags(found.groupValues[1]).ifEmpty { null }
        }

        internal fun stripTags(s: String): String = decode(s.replace(TAG, " ").replace(SPACES, " ").trim())

        /** Turns &amp; &lt; &gt; &quot; &apos; &nbsp; and numeric references (&#233; &#xE9;) into the characters. */
        internal fun decode(s: String): String {
            if ('&' !in s) return s
            return ENTITY.replace(s) { m ->
                val g = m.groupValues[1]
                when {
                    g == "amp" -> "&"
                    g == "lt" -> "<"
                    g == "gt" -> ">"
                    g == "quot" -> "\""
                    g == "apos" -> "'"
                    g == "nbsp" -> "\u00a0"
                    g.startsWith("#x") || g.startsWith("#X") -> codePoint(g.substring(2).toIntOrNull(16)) ?: m.value
                    g.startsWith("#") -> codePoint(g.substring(1).toIntOrNull()) ?: m.value
                    else -> m.value
                }
            }
        }

        private fun codePoint(cp: Int?): String? {
            if (cp == null) return null
            return try {
                String(Character.toChars(cp))
            } catch (e: IllegalArgumentException) {
                null
            }
        }

        /**
         * A path in the zip: [href] seen from the folder [baseDir], without the fragment and the query, with %20 and
         * the like decoded, and with "." and ".." folded away. The result never starts with "/" and never leaves the zip.
         */
        fun resolve(baseDir: String, href: String): String {
            val clean = href.substringBefore('#').substringBefore('?')
            val decoded = try {
                URLDecoder.decode(clean.replace("+", "%2B"), "UTF-8")
            } catch (e: Exception) {
                clean
            }
            val joined = if (decoded.startsWith("/") || baseDir.isEmpty()) decoded else "$baseDir/$decoded"
            val parts = ArrayList<String>()
            for (part in joined.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    else -> parts.add(part)
                }
            }
            return parts.joinToString("/")
        }

        /** Puts a style block into a page: before </head>, else before <body>, else at the start. */
        fun injectStyle(html: String, css: String): String {
            val tag = "<style>$css</style>"
            val head = HEAD_END.find(html)
            if (head != null) return html.substring(0, head.range.first) + tag + html.substring(head.range.first)
            val body = BODY_START.find(html)
            if (body != null) return html.substring(0, body.range.first) + tag + html.substring(body.range.first)
            return tag + html
        }

        fun guessMime(path: String): String = when (FileKinds.ext(path)) {
            "xhtml", "xht" -> "application/xhtml+xml"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "webp" -> "image/webp"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ncx", "xml" -> "application/xml"
            else -> "application/octet-stream"
        }

        /**
         * Bounded checks of the zip before anything is read from it: a size limit, a limit on the number of entries and
         * on the unpacked size, no path that leaves the archive, and no suspicious compression ratio (a zip bomb).
         */
        fun validate(file: File) {
            if (!file.isFile || file.length() !in 1..MAX_SOURCE_BYTES) throw UnsafeEpubException("The EPUB is empty or too large")
            ZipFile(file).use { zip ->
                val names = HashSet<String>()
                var count = 0
                var expanded = 0L
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    count++
                    if (count > MAX_ENTRIES) throw UnsafeEpubException("The EPUB has too many entries")
                    if (!names.add(validateName(entry.name, entry.isDirectory))) throw UnsafeEpubException("The EPUB has a duplicate entry")
                    val size = entry.size
                    val packed = entry.compressedSize
                    if (size < 0 || packed < 0 || size > MAX_ENTRY_BYTES) throw UnsafeEpubException("The EPUB has an entry of an invalid size")
                    if (size > RATIO_CHECK_FROM_BYTES && (packed == 0L || size > packed * MAX_COMPRESSION_RATIO)) {
                        throw UnsafeEpubException("The EPUB has an entry with a suspicious compression ratio")
                    }
                    if (expanded > MAX_EXPANDED_BYTES - size) throw UnsafeEpubException("The EPUB unpacks beyond its safety limit")
                    expanded += size
                }
            }
        }

        internal fun validateName(name: String, isDirectory: Boolean): String {
            val normalized = if (isDirectory && name.endsWith('/')) name.dropLast(1) else name
            if (normalized.isBlank() || normalized.startsWith('/') || '\\' in normalized || '\u0000' in normalized ||
                Regex("[A-Za-z]:/.*").matches(normalized)
            ) {
                throw UnsafeEpubException("The EPUB has an invalid path")
            }
            if (normalized.split('/').any { it.isBlank() || it == "." || it == ".." }) {
                throw UnsafeEpubException("The EPUB has a path that leaves the archive")
            }
            return normalized
        }
    }
}
