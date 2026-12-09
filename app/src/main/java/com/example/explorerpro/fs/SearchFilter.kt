// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** The kinds of file the search filter can ask for. [kinds] is empty for "any type". */
enum class KindGroup(val kinds: Set<Kind>) {
    ANY(emptySet()),
    IMAGES(setOf(Kind.IMAGE)),
    VIDEOS(setOf(Kind.VIDEO)),
    AUDIO(setOf(Kind.AUDIO)),
    DOCS(setOf(Kind.PDF, Kind.DOC, Kind.TEXT)),
    ARCHIVES(setOf(Kind.ARCHIVE)),
    APKS(setOf(Kind.APK)),
    FOLDERS(setOf(Kind.FOLDER))
}

/**
 * Extra conditions for the search, on top of the name: type, smallest size and how recently the file
 * changed. With a filter on, an empty search box lists everything that passes it
 * ("all videos over 100 MB changed in the last 7 days").
 */
data class SearchFilter(
    val group: KindGroup = KindGroup.ANY,
    val minSize: Long = 0L,
    val withinDays: Int = 0,
    /** Look for the typed words inside the text files instead of in the names. */
    val inContent: Boolean = false
) {
    /** Conditions on the files themselves. ([inContent] is not one of them: it needs a typed word to do anything.) */
    val active: Boolean get() = group != KindGroup.ANY || minSize > 0L || withinDays != 0

    /** Anything at all is switched on (the filter button is shown as "on"). */
    val anything: Boolean get() = active || inContent

    fun accept(e: Entry, now: Long = System.currentTimeMillis()): Boolean {
        if (group != KindGroup.ANY && e.kind !in group.kinds) return false
        if (minSize > 0L && (e.dir || e.size < minSize)) return false
        // Positive: changed within that many days. Negative: changed more than that many days ago.
        val cutoff = now - kotlin.math.abs(withinDays) * DAY_MS
        if (withinDays > 0 && e.modified < cutoff) return false
        if (withinDays < 0 && e.modified > cutoff) return false
        return true
    }

    companion object {
        val NONE = SearchFilter()
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}

/**
 * Turns what the user typed in the search box into a test for a file name:
 *  - plain text: the name contains it (upper / lower case does not matter)
 *  - with `*` or `?`: a wildcard pattern that has to fit the whole name ("*.jpg", "IMG_20??*")
 *  - starting with `re:`: a regular expression ("re:^report_\d{4}")
 */
object NameMatch {

    fun of(query: String): (String) -> Boolean {
        val q = query.trim()
        if (q.isEmpty()) return { true }

        if (q.startsWith("re:", ignoreCase = true) && q.length > 3) {
            try {
                val p = Pattern.compile(q.substring(3), Pattern.CASE_INSENSITIVE)
                return { name -> p.matcher(name).find() }
            } catch (_: PatternSyntaxException) {
                // a half-typed expression: fall through and treat it as plain text
            }
        }

        if (q.indexOf('*') >= 0 || q.indexOf('?') >= 0) {
            val p = Pattern.compile(globToRegex(q), Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
            return { name -> p.matcher(name).matches() }
        }

        return { name -> name.contains(q, ignoreCase = true) }
    }

    private fun globToRegex(glob: String): String {
        val sb = StringBuilder()
        val literal = StringBuilder()
        fun flush() {
            if (literal.isNotEmpty()) {
                sb.append(Pattern.quote(literal.toString()))
                literal.setLength(0)
            }
        }
        for (c in glob) {
            when (c) {
                '*' -> {
                    flush()
                    sb.append(".*")
                }

                '?' -> {
                    flush()
                    sb.append('.')
                }

                else -> literal.append(c)
            }
        }
        flush()
        return sb.toString()
    }
}
