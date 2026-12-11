// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/**
 * Just enough JSON for the manifest.json of an XAPK and the info.json of an APKM. It is written by hand, not taken from
 * org.json, so it also runs in the unit tests, where the Android classes are empty stubs.
 * Objects become Map, arrays List, numbers Long or Double, and the rest String, Boolean or null.
 */
object MiniJson {

    fun parse(s: String): Any? = Reader(s).run {
        val v = value()
        skipSpace()
        v
    }

    private class Reader(private val s: String) {
        private var i = 0

        fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            skipSpace()
            if (i >= s.length) throw IllegalArgumentException("unexpected end")
            val c = s[i]
            return when {
                c == '{' -> obj()
                c == '[' -> arr()
                c == '"' -> str()
                c == 't' -> {
                    i += 4
                    true
                }
                c == 'f' -> {
                    i += 5
                    false
                }
                c == 'n' -> {
                    i += 4
                    null
                }
                c == '-' || c.isDigit() -> num()
                else -> throw IllegalArgumentException("bad json at $i")
            }
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            i++
            skipSpace()
            if (s[i] == '}') {
                i++
                return map
            }
            while (true) {
                skipSpace()
                val key = str()
                skipSpace()
                i++ // the ':'
                map[key] = value()
                skipSpace()
                if (s[i++] == '}') return map
            }
        }

        private fun arr(): List<Any?> {
            val list = ArrayList<Any?>()
            i++
            skipSpace()
            if (s[i] == ']') {
                i++
                return list
            }
            while (true) {
                list.add(value())
                skipSpace()
                if (s[i++] == ']') return list
            }
        }

        private fun str(): String {
            val out = StringBuilder()
            i++
            while (s[i] != '"') {
                val c = s[i++]
                if (c == '\\') {
                    when (val e = s[i++]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'u' -> {
                            out.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> out.append(e)
                    }
                } else {
                    out.append(c)
                }
            }
            i++
            return out.toString()
        }

        private fun num(): Number {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val text = s.substring(start, i)
            return text.toLongOrNull() ?: text.toDouble()
        }
    }
}
